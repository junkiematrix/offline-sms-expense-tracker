package com.spendsense.offlinetracker.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.ai.ModelCatalog
import com.spendsense.offlinetracker.ai.ModelDownloadState
import com.spendsense.offlinetracker.ai.ModelEngineStatus
import com.spendsense.offlinetracker.ai.SlmModelSpec
import com.spendsense.offlinetracker.data.preferences.SettingsState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AiEngineScreen(
    downloadState: ModelDownloadState,
    settings: SettingsState,
    onSelectModel: (SlmModelSpec) -> Unit,
    onCustomUrlChange: (String) -> Unit,
    onStartOrResumeDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModels: () -> Unit,
    onImportLocalModel: (Uri) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onGpuBackendChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalModel(uri)
    }

    val selectedSpec = ModelCatalog.findById(settings.selectedModelId)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Status Hero Card
        item(key = "engine_status_card") {
            val statusBadge = when (downloadState.status) {
                ModelEngineStatus.NOT_DOWNLOADED -> "Not Downloaded"
                ModelEngineStatus.DOWNLOADING -> "Downloading Model"
                ModelEngineStatus.PAUSED -> "Download Paused"
                ModelEngineStatus.READY -> "Ready — 100% Offline"
            }
            val badgeContainer = when (downloadState.status) {
                ModelEngineStatus.READY -> MaterialTheme.colorScheme.primaryContainer
                ModelEngineStatus.DOWNLOADING -> MaterialTheme.colorScheme.secondaryContainer
                ModelEngineStatus.PAUSED -> MaterialTheme.colorScheme.tertiaryContainer
                ModelEngineStatus.NOT_DOWNLOADED -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val badgeContent = when (downloadState.status) {
                ModelEngineStatus.READY -> MaterialTheme.colorScheme.onPrimaryContainer
                ModelEngineStatus.DOWNLOADING -> MaterialTheme.colorScheme.onSecondaryContainer
                ModelEngineStatus.PAUSED -> MaterialTheme.colorScheme.onTertiaryContainer
                ModelEngineStatus.NOT_DOWNLOADED -> MaterialTheme.colorScheme.onSurface
            }

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "LiteRT-LM On-Device AI",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = badgeContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (downloadState.status == ModelEngineStatus.READY) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = badgeContent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = statusBadge,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = badgeContent
                            )
                        }
                    }

                    if (downloadState.activeModelName.isNotBlank()) {
                        Text(
                            text = "Model file: ${downloadState.activeModelName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (downloadState.status == ModelEngineStatus.DOWNLOADING ||
                        downloadState.status == ModelEngineStatus.PAUSED
                    ) {
                        LinearWavyProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${formatMb(downloadState.downloadedBytes)} / ${formatMb(downloadState.totalBytes)} (${(downloadState.progress * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    downloadState.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (downloadState.status) {
                            ModelEngineStatus.NOT_DOWNLOADED -> {
                                Button(
                                    onClick = onStartOrResumeDownload,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Download ${selectedSpec.displayName.substringBefore(" (")}")
                                }
                            }
                            ModelEngineStatus.DOWNLOADING -> {
                                FilledTonalButton(
                                    onClick = onPauseDownload,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Icon(Icons.Rounded.Pause, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pause")
                                }
                                OutlinedButton(
                                    onClick = onCancelDownload,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Icon(Icons.Rounded.Cancel, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Cancel")
                                }
                            }
                            ModelEngineStatus.PAUSED -> {
                                Button(
                                    onClick = onStartOrResumeDownload,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Resume")
                                }
                                OutlinedButton(
                                    onClick = onCancelDownload,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Icon(Icons.Rounded.Cancel, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Cancel")
                                }
                            }
                            ModelEngineStatus.READY -> {
                                OutlinedButton(
                                    onClick = onDeleteModels,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Remove Model")
                                }
                            }
                        }
                    }

                    // Offline SAF Sideloading
                    FilledTonalButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Import Local .litertlm File (Sideload)")
                    }
                }
            }
        }

        // Preferences & Storage Check
        item(key = "engine_prefs_card") {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Available App Storage: ${formatGb(downloadState.availableStorageBytes)}",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Download on Wi-Fi only", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Prevent large model downloads on cellular data",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.wifiOnlyDownload,
                            onCheckedChange = onWifiOnlyChange
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Prefer GPU Delegate", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Automatically falls back to CPU if GPU init fails",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.useGpuBackend,
                            onCheckedChange = onGpuBackendChange
                        )
                    }

                    OutlinedTextField(
                        value = settings.customModelUrl,
                        onValueChange = onCustomUrlChange,
                        label = { Text("Optional Custom .litertlm URL Override") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Catalog Selection
        item(key = "catalog_header") {
            Text(
                text = "Recommended Quantized Models",
                style = MaterialTheme.typography.titleLarge
            )
        }

        items(
            items = ModelCatalog.recommendedModels,
            key = { it.id }
        ) { spec ->
            val selected = spec.id == settings.selectedModelId
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .clickable { onSelectModel(spec) }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { onSelectModel(spec) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = spec.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "~${formatMb(spec.approxSizeBytes)} • ${spec.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

private fun formatGb(bytes: Long): String {
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.2f GB", gb)
}
