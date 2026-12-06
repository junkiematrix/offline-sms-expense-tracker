package com.spendsense.offlinetracker.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

sealed interface SlmExtractionOutcome {
    data class Transaction(
        val data: ExtractedTransaction,
        val usedDemoFallback: Boolean = false,
        val note: String? = null
    ) : SlmExtractionOutcome
    data object NotTransaction : SlmExtractionOutcome
    data class NeedsReview(val reason: String) : SlmExtractionOutcome
    data object ModelMissing : SlmExtractionOutcome
}

/**
 * Single owner of LiteRT-LM Engine and Conversation AutoCloseable lifecycle.
 * - Initializes Engine strictly on a single-thread background executor.
 * - Uses disk cacheDir + 512-token KV budget + multi-thread CPU backend for low latency.
 * - Keeps Engine warm across consecutive messages and auto-closes after 2 minutes of idle
 *   (or immediately on low-memory trim callbacks) to prevent OOM on mid-range devices.
 */
class LiteRtSlmManager(
    private val modelDownloadManager: ModelDownloadManager,
    private val cacheRootDir: File? = null
) : AutoCloseable {

    private val inferenceExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "LiteRtLmInferenceThread").apply { isDaemon = true }
    }
    private val inferenceDispatcher = inferenceExecutor.asCoroutineDispatcher()

    private var engine: Engine? = null
    private var loadedModelPath: String? = null
    private var loadedUseGpu: Boolean? = null
    private var engineInitialized = false
    private val closed = AtomicBoolean(false)
    private var pendingIdleRelease: ScheduledFuture<*>? = null

    suspend fun extractTransaction(
        smsSender: String,
        smsBody: String,
        useGpu: Boolean,
        releaseAfterInference: Boolean = false
    ): SlmExtractionOutcome = withContext(inferenceDispatcher) {
        cancelScheduledIdleRelease()
        val modelFile = modelDownloadManager.findReadyModelFile()
            ?: return@withContext SlmExtractionOutcome.ModelMissing

        var conversation: Conversation? = null
        try {
            val activeEngine = ensureEngineInitialized(modelFile, useGpu)
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(TransactionJsonParser.SYSTEM_PROMPT),
                samplerConfig = SamplerConfig(
                    topK = 20,
                    topP = 0.9,
                    temperature = 0.0,
                    seed = 42
                ),
                extraContext = mapOf("enable_thinking" to false),
                thinkingConfig = ThinkingConfig(enableThinking = false)
            )
            conversation = activeEngine.createConversation(convConfig)

            val prompt = "Sender: $smsSender\nSMS: $smsBody\nJSON:"
            val firstResponse = extractText(conversation.sendMessage(prompt))
            when (val firstParse = TransactionJsonParser.parse(firstResponse)) {
                is ParseResult.Success -> {
                    return@withContext SlmExtractionOutcome.Transaction(firstParse.transaction)
                }
                is ParseResult.NotTransaction -> {
                    if (!TransactionJsonParser.looksLikeCompletedTransaction(smsBody)) {
                        return@withContext SlmExtractionOutcome.NotTransaction
                    }
                    val correctionResponse = extractText(
                        conversation.sendMessage(TransactionJsonParser.MISCLASSIFIED_TXN_RETRY_PROMPT)
                    )
                    return@withContext when (val corrected = TransactionJsonParser.parse(correctionResponse)) {
                        is ParseResult.Success -> SlmExtractionOutcome.Transaction(
                            data = corrected.transaction,
                            note = "Verified via SLM retry"
                        )
                        else -> {
                            val fallback = TransactionJsonParser.extractTransactionFallback(smsBody)
                            if (fallback != null) {
                                SlmExtractionOutcome.Transaction(
                                    data = fallback,
                                    usedDemoFallback = true,
                                    note = "Recovered via transaction guard after SLM false negative"
                                )
                            } else {
                                SlmExtractionOutcome.NeedsReview("SLM classified as non-transaction despite spend indicators")
                            }
                        }
                    }
                }
                is ParseResult.Malformed -> {
                    val retryResponse = extractText(
                        conversation.sendMessage(TransactionJsonParser.STRICT_RETRY_PROMPT)
                    )
                    when (val retryParse = TransactionJsonParser.parse(retryResponse)) {
                        is ParseResult.Success -> return@withContext SlmExtractionOutcome.Transaction(retryParse.transaction)
                        is ParseResult.NotTransaction -> {
                            if (TransactionJsonParser.looksLikeCompletedTransaction(smsBody)) {
                                val fallback = TransactionJsonParser.extractTransactionFallback(smsBody)
                                if (fallback != null) {
                                    return@withContext SlmExtractionOutcome.Transaction(
                                        data = fallback,
                                        usedDemoFallback = true,
                                        note = "Recovered via transaction guard"
                                    )
                                }
                            }
                            return@withContext SlmExtractionOutcome.NotTransaction
                        }
                        is ParseResult.Malformed -> {
                            val fallback = TransactionJsonParser.extractTransactionFallback(smsBody)
                            return@withContext if (fallback != null) {
                                SlmExtractionOutcome.Transaction(
                                    data = fallback,
                                    usedDemoFallback = true,
                                    note = "Recovered after malformed SLM JSON"
                                )
                            } else {
                                SlmExtractionOutcome.NeedsReview(retryParse.reason)
                            }
                        }
                    }
                }
            }
        } catch (err: Exception) {
            return@withContext SlmExtractionOutcome.NeedsReview(
                err.localizedMessage ?: "LiteRT-LM inference failed"
            )
        } finally {
            runCatching { conversation?.close() }
            if (releaseAfterInference) {
                releaseEngineInternal()
            } else {
                scheduleIdleRelease()
            }
        }
    }

    private fun ensureEngineInitialized(modelFile: File, useGpu: Boolean): Engine {
        val existing = engine
        if (existing != null &&
            engineInitialized &&
            loadedModelPath == modelFile.absolutePath &&
            loadedUseGpu == useGpu
        ) {
            return existing
        }

        releaseEngineInternal()
        closed.set(false)

        val optimalCpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val backend = if (useGpu) Backend.GPU() else Backend.CPU(threadCount = optimalCpuThreads)
        return try {
            initEngineWithBackend(modelFile, backend).also {
                loadedUseGpu = useGpu
            }
        } catch (gpuErr: Exception) {
            if (useGpu) {
                initEngineWithBackend(modelFile, Backend.CPU(threadCount = optimalCpuThreads)).also {
                    loadedUseGpu = false
                }
            } else {
                throw gpuErr
            }
        }
    }

    private fun initEngineWithBackend(modelFile: File, backend: Backend): Engine {
        val cacheDirPath = cacheRootDir?.let { File(it, "litertlm_cache").apply { mkdirs() }.absolutePath }
        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = backend,
            maxNumTokens = 512,
            cacheDir = cacheDirPath
        )
        val candidate = Engine(config)
        var initialized = false
        try {
            candidate.initialize()
            initialized = true
            engine = candidate
            engineInitialized = true
            loadedModelPath = modelFile.absolutePath
            return candidate
        } finally {
            if (!initialized) {
                engine = null
                engineInitialized = false
                loadedModelPath = null
            }
        }
    }

    private fun extractText(message: Message): String {
        val parts = message.contents.contents
            .filterIsInstance<Content.Text>()
            .joinToString("") { it.text }
        return parts.ifBlank { message.toString() }
    }

    private fun scheduleIdleRelease() {
        cancelScheduledIdleRelease()
        if (!inferenceExecutor.isShutdown) {
            pendingIdleRelease = inferenceExecutor.schedule(
                { releaseEngineInternal() },
                IDLE_RELEASE_SECONDS,
                TimeUnit.SECONDS
            )
        }
    }

    private fun cancelScheduledIdleRelease() {
        pendingIdleRelease?.cancel(false)
        pendingIdleRelease = null
    }

    fun releaseEngineAsync() {
        if (!inferenceExecutor.isShutdown) {
            inferenceExecutor.execute { releaseEngineInternal() }
        }
    }

    suspend fun releaseEngine() = withContext(inferenceDispatcher) {
        cancelScheduledIdleRelease()
        releaseEngineInternal()
    }

    private fun releaseEngineInternal() {
        if (engineInitialized && closed.compareAndSet(false, true)) {
            runCatching { engine?.close() }
        }
        engine = null
        engineInitialized = false
        loadedModelPath = null
        loadedUseGpu = null
    }

    override fun close() {
        cancelScheduledIdleRelease()
        if (!inferenceExecutor.isShutdown) {
            runCatching {
                inferenceExecutor.submit { releaseEngineInternal() }.get(2, TimeUnit.SECONDS)
            }
            inferenceExecutor.shutdownNow()
        }
    }

    companion object {
        private const val IDLE_RELEASE_SECONDS = 120L
    }
}
