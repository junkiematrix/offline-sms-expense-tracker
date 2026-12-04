package com.spendsense.offlinetracker.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.spendsense.offlinetracker.data.preferences.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

enum class ModelEngineStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PAUSED,
    READY
}

data class ModelDownloadState(
    val status: ModelEngineStatus = ModelEngineStatus.NOT_DOWNLOADED,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val activeModelName: String = "",
    val activeModelPath: String? = null,
    val availableStorageBytes: Long = 0L,
    val errorMessage: String? = null
)

class ModelDownloadManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    private val _state = MutableStateFlow(refreshInitialState())
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    fun refreshState(): ModelDownloadState {
        val current = refreshInitialState()
        if (_state.value.status != ModelEngineStatus.DOWNLOADING) {
            _state.value = current
        }
        return _state.value
    }

    private fun refreshInitialState(): ModelDownloadState {
        val avail = queryAvailableStorageBytes()
        val readyFile = findReadyModelFile()
        if (readyFile != null) {
            return ModelDownloadState(
                status = ModelEngineStatus.READY,
                progress = 1f,
                downloadedBytes = readyFile.length(),
                totalBytes = readyFile.length(),
                activeModelName = readyFile.name,
                activeModelPath = readyFile.absolutePath,
                availableStorageBytes = avail
            )
        }

        val partFile = modelsDir.listFiles()?.firstOrNull { it.name.endsWith(".litertlm.part") }
        if (partFile != null && partFile.length() > 0L) {
            val spec = ModelCatalog.findById(preferences.state.value.selectedModelId)
            val total = spec.approxSizeBytes.coerceAtLeast(partFile.length())
            return ModelDownloadState(
                status = ModelEngineStatus.PAUSED,
                progress = (partFile.length().toFloat() / total.toFloat()).coerceIn(0f, 0.99f),
                downloadedBytes = partFile.length(),
                totalBytes = total,
                activeModelName = partFile.name.removeSuffix(".part"),
                activeModelPath = null,
                availableStorageBytes = avail
            )
        }

        return ModelDownloadState(
            status = ModelEngineStatus.NOT_DOWNLOADED,
            availableStorageBytes = avail
        )
    }

    fun findReadyModelFile(): File? {
        val files = modelsDir.listFiles()?.filter {
            it.isFile && it.name.endsWith(".litertlm", ignoreCase = true) && it.length() > 1024L
        }.orEmpty()
        if (files.isEmpty()) return null
        val selected = ModelCatalog.findById(preferences.state.value.selectedModelId)
        return files.firstOrNull { it.name == selected.fileName } ?: files.maxByOrNull { it.lastModified() }
    }

    fun startOrResumeDownload(spec: SlmModelSpec, customUrl: String? = null) {
        if (downloadJob?.isActive == true) return
        val effectiveUrl = customUrl?.trim()?.takeIf { it.isNotEmpty() } ?: spec.downloadUrl

        if (preferences.state.value.wifiOnlyDownload && !isOnWifiOrUnmetered()) {
            _state.value = _state.value.copy(
                errorMessage = "Wi-Fi only mode is enabled. Connect to Wi-Fi or disable the Wi-Fi preference."
            )
            return
        }

        val avail = queryAvailableStorageBytes()
        if (avail < spec.approxSizeBytes + 150L * 1024L * 1024L) {
            _state.value = _state.value.copy(
                availableStorageBytes = avail,
                errorMessage = "Insufficient free storage. At least ${(spec.approxSizeBytes / (1024 * 1024)) + 150} MB free space is recommended."
            )
            return
        }

        downloadJob = scope.launch {
            val targetFile = File(modelsDir, spec.fileName)
            val partFile = File(modelsDir, "${spec.fileName}.part")
            var connection: HttpURLConnection? = null

            try {
                var existingBytes = if (partFile.exists()) partFile.length() else 0L
                val resolved = openConnectionFollowingRedirects(effectiveUrl, existingBytes)
                connection = resolved.first
                var responseCode = resolved.second

                if (responseCode == 416) {
                    // Range not satisfiable (stale partial file); restart cleanly
                    connection.disconnect()
                    partFile.delete()
                    existingBytes = 0L
                    val retry = openConnectionFollowingRedirects(effectiveUrl, 0L)
                    connection = retry.first
                    responseCode = retry.second
                }

                if (responseCode == HttpURLConnection.HTTP_OK) {
                    // Server returned full body; overwrite partial file from byte 0
                    existingBytes = 0L
                } else if (responseCode != HttpURLConnection.HTTP_PARTIAL) {
                    throw IllegalStateException("HTTP $responseCode while downloading ${spec.fileName}")
                }

                val contentLen = connection.contentLengthLong
                val totalBytes = when {
                    responseCode == HttpURLConnection.HTTP_PARTIAL && contentLen > 0L -> existingBytes + contentLen
                    contentLen > 0L -> contentLen
                    else -> spec.approxSizeBytes
                }

                _state.value = ModelDownloadState(
                    status = ModelEngineStatus.DOWNLOADING,
                    progress = if (totalBytes > 0L) (existingBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f,
                    downloadedBytes = existingBytes,
                    totalBytes = totalBytes,
                    activeModelName = spec.fileName,
                    availableStorageBytes = queryAvailableStorageBytes(),
                    errorMessage = null
                )

                connection.inputStream.use { input ->
                    FileOutputStream(partFile, existingBytes > 0L).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var bytesDownloaded = existingBytes
                        var lastUiEmit = 0L
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesDownloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUiEmit >= 120L) {
                                lastUiEmit = now
                                val p = if (totalBytes > 0L) {
                                    (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                } else 0f
                                _state.value = _state.value.copy(
                                    status = ModelEngineStatus.DOWNLOADING,
                                    progress = p,
                                    downloadedBytes = bytesDownloaded,
                                    totalBytes = totalBytes
                                )
                            }
                        }
                        output.flush()
                    }
                }

                if (!isActive) return@launch

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    throw IllegalStateException("Failed to finalize downloaded model file")
                }

                _state.value = ModelDownloadState(
                    status = ModelEngineStatus.READY,
                    progress = 1f,
                    downloadedBytes = targetFile.length(),
                    totalBytes = targetFile.length(),
                    activeModelName = targetFile.name,
                    activeModelPath = targetFile.absolutePath,
                    availableStorageBytes = queryAvailableStorageBytes(),
                    errorMessage = null
                )
            } catch (_: CancellationException) {
                val partialSize = if (partFile.exists()) partFile.length() else 0L
                val total = spec.approxSizeBytes.coerceAtLeast(partialSize)
                _state.value = _state.value.copy(
                    status = if (partialSize > 0L) ModelEngineStatus.PAUSED else ModelEngineStatus.NOT_DOWNLOADED,
                    downloadedBytes = partialSize,
                    progress = if (total > 0L) (partialSize.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0f,
                    availableStorageBytes = queryAvailableStorageBytes()
                )
            } catch (err: Exception) {
                val partialSize = if (partFile.exists()) partFile.length() else 0L
                _state.value = _state.value.copy(
                    status = if (partialSize > 0L) ModelEngineStatus.PAUSED else ModelEngineStatus.NOT_DOWNLOADED,
                    downloadedBytes = partialSize,
                    availableStorageBytes = queryAvailableStorageBytes(),
                    errorMessage = err.localizedMessage ?: "Download interrupted"
                )
            } finally {
                connection?.disconnect()
            }
        }
    }

    fun pauseDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        modelsDir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        refreshState()
    }

    fun deleteReadyModels() {
        downloadJob?.cancel()
        downloadJob = null
        modelsDir.listFiles()?.forEach { it.delete() }
        refreshState()
    }

    fun importLocalModel(uri: Uri) {
        scope.launch {
            try {
                val displayName = resolveFileName(uri) ?: "imported-model.litertlm"
                if (!displayName.endsWith(".litertlm", ignoreCase = true)) {
                    _state.value = _state.value.copy(
                        errorMessage = "Please select a valid .litertlm model file."
                    )
                    return@launch
                }

                val targetFile = File(modelsDir, displayName)
                val partFile = File(modelsDir, "$displayName.part")
                _state.value = _state.value.copy(
                    status = ModelEngineStatus.DOWNLOADING,
                    progress = 0f,
                    activeModelName = displayName,
                    errorMessage = null
                )

                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("Cannot open selected model file")

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    throw IllegalStateException("Failed to import model into private storage")
                }

                _state.value = ModelDownloadState(
                    status = ModelEngineStatus.READY,
                    progress = 1f,
                    downloadedBytes = targetFile.length(),
                    totalBytes = targetFile.length(),
                    activeModelName = targetFile.name,
                    activeModelPath = targetFile.absolutePath,
                    availableStorageBytes = queryAvailableStorageBytes()
                )
            } catch (err: Exception) {
                _state.value = _state.value.copy(
                    status = ModelEngineStatus.NOT_DOWNLOADED,
                    errorMessage = err.localizedMessage ?: "Failed to import .litertlm file"
                )
            }
        }
    }

    private fun openConnectionFollowingRedirects(
        startUrl: String,
        rangeStartBytes: Long,
        maxRedirects: Int = 10
    ): Pair<HttpURLConnection, Int> {
        var currentUrl = startUrl
        repeat(maxRedirects) {
            val urlObj = URL(currentUrl)
            val conn = (urlObj.openConnection() as HttpURLConnection).apply {
                connectTimeout = 25_000
                readTimeout = 45_000
                // Handle cross-host redirects manually (e.g. huggingface.co -> us.aws.cdn.hf.co)
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "SpendSenseOffline/1.0 (Android)")
                if (rangeStartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStartBytes-")
                }
            }
            conn.connect()
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("HTTP $code redirect missing Location header")
                }
                currentUrl = URL(urlObj, location).toString()
            } else {
                return conn to code
            }
        }
        throw IllegalStateException("Too many HTTP redirects while downloading model")
    }

    fun queryAvailableStorageBytes(): Long {
        val stat = StatFs(context.filesDir.absolutePath)
        return stat.availableBytes
    }

    private fun isOnWifiOrUnmetered(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
