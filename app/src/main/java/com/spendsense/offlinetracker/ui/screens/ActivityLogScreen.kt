package com.spendsense.offlinetracker.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ActivityFilter(val label: String) {
    ALL("All"),
    PROCESSED("Processed"),
    IGNORED("Ignored"),
    REVIEW("Review")
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActivityLogScreen(
    logs: List<ActivityLogEntry>,
    isSyncingInbox: Boolean,
    hasSmsPermissions: Boolean,
    onScanInboxNow: () -> Unit,
    onClearLogs: () -> Unit,
    onQuickTrackSender: (senderId: String) -> Unit,
    onTrackAndProcessSince: (ActivityLogEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(ActivityFilter.ALL) }

    val filtered = remember(logs, selectedFilter) {
        when (selectedFilter) {
            ActivityFilter.ALL -> logs
            ActivityFilter.PROCESSED -> logs.filter {
                it.outcome == ActivityOutcome.PROCESSED_TRANSACTION ||
                    it.outcome == ActivityOutcome.QUEUED_FOR_AI
            }
            ActivityFilter.IGNORED -> logs.filter {
                it.outcome == ActivityOutcome.IGNORED_NO_TRACKED_SENDERS ||
                    it.outcome == ActivityOutcome.IGNORED_SENDER_MISMATCH ||
                    it.outcome == ActivityOutcome.IGNORED_DUPLICATE ||
                    it.outcome == ActivityOutcome.DISCARDED_NON_TRANSACTION
            }
            ActivityFilter.REVIEW -> logs.filter {
                it.outcome == ActivityOutcome.NEEDS_REVIEW ||
                    it.outcome == ActivityOutcome.ERROR
            }
        }
    }

    val dayFormat = remember { SimpleDateFormat("EEEE, dd MMM yyyy", Locale.getDefault()) }
    val groupedByDay = remember(filtered) {
        filtered.groupBy { dayFormat.format(Date(it.timestamp)) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "activity_controls") {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Activity Monitor",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Audit trail of every SMS & notification received and why it was processed or ignored.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onScanInboxNow,
                            enabled = hasSmsPermissions && !isSyncingInbox,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isSyncingInbox) "Scanning..." else "Scan Recent SMS")
                        }
                        OutlinedButton(
                            onClick = onClearLogs,
                            enabled = logs.isNotEmpty(),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear")
                        }
                    }

                    if (isSyncingInbox) {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActivityFilter.entries.forEach { f ->
                            FilterChip(
                                selected = selectedFilter == f,
                                onClick = { selectedFilter = f },
                                label = { Text(f.label) }
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "activity_empty") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No activity logged yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "When an SMS arrives (or when you tap Scan Recent SMS), every decision is recorded here by day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            groupedByDay.forEach { (dayLabel, entries) ->
                item(key = "day_header_$dayLabel") {
                    val processedCount = entries.count { it.outcome == ActivityOutcome.PROCESSED_TRANSACTION }
                    val ignoredCount = entries.count {
                        it.outcome == ActivityOutcome.IGNORED_SENDER_MISMATCH ||
                            it.outcome == ActivityOutcome.IGNORED_NO_TRACKED_SENDERS ||
                            it.outcome == ActivityOutcome.IGNORED_DUPLICATE ||
                            it.outcome == ActivityOutcome.DISCARDED_NON_TRANSACTION
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = dayLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "$processedCount processed • $ignoredCount ignored",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(
                    items = entries,
                    key = { "log_${it.id}" }
                ) { entry ->
                    ActivityLogCard(
                        entry = entry,
                        onQuickTrackSender = { onQuickTrackSender(entry.senderId) },
                        onTrackAndProcessSince = { onTrackAndProcessSince(entry) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivityLogCard(
    entry: ActivityLogEntry,
    onQuickTrackSender: () -> Unit,
    onTrackAndProcessSince: () -> Unit
) {
    val timeLabel = remember(entry.timestamp) {
        SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(entry.timestamp))
    }

    val (badgeLabel, badgeContainer, badgeContent) = when (entry.outcome) {
        ActivityOutcome.PROCESSED_TRANSACTION -> Triple(
            "Processed",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        ActivityOutcome.QUEUED_FOR_AI -> Triple(
            "Queued for AI",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        ActivityOutcome.DISCARDED_NON_TRANSACTION -> Triple(
            "OTP / Promo Ignored",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        ActivityOutcome.IGNORED_SENDER_MISMATCH -> Triple(
            "Ignored: Sender Mismatch",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        ActivityOutcome.IGNORED_NO_TRACKED_SENDERS -> Triple(
            "Ignored: No Senders",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        ActivityOutcome.IGNORED_DUPLICATE -> Triple(
            "Ignored: Duplicate",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        ActivityOutcome.NEEDS_REVIEW -> Triple(
            "Needs Review",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        ActivityOutcome.ERROR -> Triple(
            "Error",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
    }

    val sourceText = when (entry.source) {
        "SMS_RECEIVER" -> "SMS"
        "INBOX_SYNC" -> "Inbox Sync"
        "EMAIL_NOTIF" -> "Email Notif"
        "RCS_NOTIF" -> "RCS Notif"
        "TEST_PARSER" -> "Test Parser"
        else -> entry.source
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.senderId} • $sourceText",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = badgeContainer
            ) {
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = badgeContent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            Text(
                text = entry.details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (entry.messagePreview.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = entry.messagePreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (entry.outcome == ActivityOutcome.IGNORED_SENDER_MISMATCH ||
                entry.outcome == ActivityOutcome.IGNORED_NO_TRACKED_SENDERS
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = onQuickTrackSender,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Track '${entry.senderId}'")
                    }

                    Button(
                        onClick = onTrackAndProcessSince,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Track & Process Since")
                    }
                }
            }
        }
    }
}
