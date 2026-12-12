package com.spendsense.offlinetracker.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.TagColors
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.notifications.NotificationHelper
import com.spendsense.offlinetracker.ui.BatchReviewItem
import com.spendsense.offlinetracker.ui.BatchReviewState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun BatchTransactionReviewSheet(
    state: BatchReviewState,
    tags: List<ExpenseTag>,
    onSelectTag: (recordId: Long, tagName: String?) -> Unit,
    onAmountChange: (recordId: Long, amount: String) -> Unit,
    onRecipientChange: (recordId: Long, recipient: String) -> Unit,
    onSetAllSelection: (tagName: String?) -> Unit,
    onSaveAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val effectiveTags = remember(tags) {
        if (tags.isNotEmpty()) {
            tags
        } else {
            listOf(
                ExpenseTag(id = -1, name = TransactionCategory.TAG_ME, colorHex = TagColors.ME_COLOR, isDefault = true),
                ExpenseTag(id = -2, name = TransactionCategory.TAG_HOME, colorHex = TagColors.HOME_COLOR, isDefault = false)
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Consolidated Review • ${state.senderLabel}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    state.statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (state.isProcessing) {
                val progress = if (state.totalCount > 0) {
                    (state.processedCount.toFloat() / state.totalCount.toFloat()).coerceIn(0f, 1f)
                } else 0f
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (state.items.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(items = effectiveTags, key = { it.name }) { tag ->
                        TextButton(onClick = { onSetAllSelection(tag.name) }) {
                            Icon(
                                imageVector = tagIconFor(tag.name),
                                contentDescription = null,
                                tint = tagColorFor(tag.colorHex),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("All ${tag.name}")
                        }
                    }
                    item(key = "ignore_all") {
                        TextButton(onClick = { onSetAllSelection(null) }) {
                            Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ignore All")
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = state.items,
                        key = { it.record.id }
                    ) { item ->
                        BatchReviewItemCard(
                            item = item,
                            tags = effectiveTags,
                            onSelectTag = { chosen -> onSelectTag(item.record.id, chosen) },
                            onAmountChange = { amt -> onAmountChange(item.record.id, amt) },
                            onRecipientChange = { rec -> onRecipientChange(item.record.id, rec) }
                        )
                    }
                }
            } else if (!state.isProcessing) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.statusMessage ?: "No financial transactions detected for this sender.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.items.isEmpty()) "Close" else "Review Later")
                }

                if (state.items.isNotEmpty()) {
                    val addCount = state.items.count { it.selectedTagName != null }
                    Button(
                        onClick = onSaveAll,
                        enabled = !state.isProcessing,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1.6f)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save to Dashboard ($addCount)")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchReviewItemCard(
    item: BatchReviewItem,
    tags: List<ExpenseTag>,
    onSelectTag: (String?) -> Unit,
    onAmountChange: (String) -> Unit,
    onRecipientChange: (String) -> Unit
) {
    var showRaw by remember(item.record.id) { mutableStateOf(false) }
    val dateText = remember(item.record.timestamp) {
        SimpleDateFormat("dd MMM • hh:mm a", Locale.getDefault()).format(Date(item.record.timestamp))
    }
    val parsedAmount = item.editedAmount.replace(",", "").toDoubleOrNull() ?: item.record.amount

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
                    text = NotificationHelper.formatCurrency(parsedAmount, item.record.currency),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = item.editedAmount,
                    onValueChange = onAmountChange,
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(0.9f)
                )
                OutlinedTextField(
                    value = item.editedRecipient,
                    onValueChange = onRecipientChange,
                    label = { Text("Merchant") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1.3f)
                )
            }

            // All configured tags + Ignore selection
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tags.forEach { tag ->
                    val isSelected = item.selectedTagName?.equals(tag.name, ignoreCase = true) == true
                    val accent = tagColorFor(tag.colorHex)
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectTag(tag.name) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(accent, CircleShape)
                            )
                        },
                        label = { Text(tag.name) }
                    )
                }
                FilterChip(
                    selected = item.selectedTagName == null,
                    onClick = { onSelectTag(null) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Ignore") }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showRaw = !showRaw },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.note ?: "Tap to inspect SMS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = if (showRaw) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle original SMS",
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showRaw) {
                Text(
                    text = item.record.rawMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
