package com.spendsense.offlinetracker.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.sms.InboxSenderPreview

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TrackedSendersScreen(
    trackedSenders: List<TrackedSender>,
    inboxSenders: List<InboxSenderPreview>,
    isLoadingInbox: Boolean,
    hasSmsPermissions: Boolean,
    onRequestSmsPermissions: () -> Unit,
    onLoadInbox: () -> Unit,
    onAddManualSender: (pattern: String, displayName: String, mode: MatchMode) -> Unit,
    onAddInboxBatch: (List<String>) -> Unit,
    onToggleActive: (TrackedSender) -> Unit,
    onDeleteSender: (TrackedSender) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var manualPattern by remember { mutableStateOf("") }
    var manualDisplayName by remember { mutableStateOf("") }
    var matchMode by remember { mutableStateOf(MatchMode.CONTAINS) }
    var inboxQuery by remember { mutableStateOf("") }
    val selectedInboxAddresses = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(selectedTab, hasSmsPermissions) {
        if (selectedTab == 1 && hasSmsPermissions && inboxSenders.isEmpty()) {
            onLoadInbox()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!hasSmsPermissions) {
            item(key = "sms_perm_banner") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "SMS Permissions Required",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Grant READ_SMS & RECEIVE_SMS so SpendSense can list your SMS inbox senders and monitor incoming bank alerts offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onRequestSmsPermissions) {
                            Text("Grant SMS Access")
                        }
                    }
                }
            }
        }

        item(key = "onboarding_tabs") {
            ButtonGroup(
                modifier = Modifier.fillMaxWidth(),
                overflowIndicator = { menuState ->
                    ButtonGroupDefaults.OverflowIndicator(menuState = menuState)
                }
            ) {
                toggleableItem(
                    weight = 1f,
                    checked = selectedTab == 0,
                    onCheckedChange = { if (it) selectedTab = 0 },
                    label = "Manual Entry"
                )
                toggleableItem(
                    weight = 1f,
                    checked = selectedTab == 1,
                    onCheckedChange = { if (it) selectedTab = 1 },
                    label = "Pick from Inbox"
                )
            }
        }

        if (selectedTab == 0) {
            item(key = "manual_entry_card") {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Add Bank or Card Sender",
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedTextField(
                            value = manualPattern,
                            onValueChange = { manualPattern = it },
                            label = { Text("Sender ID / Pattern (e.g. FEDBNK, AD-HDFCBK)") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = manualDisplayName,
                            onValueChange = { manualDisplayName = it },
                            label = { Text("Friendly Label (e.g. Federal Bank)") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = matchMode == MatchMode.CONTAINS,
                                onClick = { matchMode = MatchMode.CONTAINS },
                                label = { Text("Partial (Contains)") }
                            )
                            FilterChip(
                                selected = matchMode == MatchMode.EXACT,
                                onClick = { matchMode = MatchMode.EXACT },
                                label = { Text("Exact Match") }
                            )
                        }
                        Button(
                            onClick = {
                                onAddManualSender(manualPattern, manualDisplayName, matchMode)
                                manualPattern = ""
                                manualDisplayName = ""
                            },
                            enabled = manualPattern.isNotBlank(),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Track Sender")
                        }
                    }
                }
            }
        } else {
            item(key = "inbox_picker_controls") {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SMS Inbox Senders",
                                style = MaterialTheme.typography.titleMedium
                            )
                            FilledTonalButton(
                                onClick = onLoadInbox,
                                enabled = hasSmsPermissions && !isLoadingInbox
                            ) {
                                Icon(Icons.Rounded.Inbox, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Refresh")
                            }
                        }
                        OutlinedTextField(
                            value = inboxQuery,
                            onValueChange = { inboxQuery = it },
                            placeholder = { Text("Filter inbox senders or message text...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isLoadingInbox) {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        val checkedList = selectedInboxAddresses.filterValues { it }.keys.toList()
                        if (checkedList.isNotEmpty()) {
                            Button(
                                onClick = {
                                    onAddInboxBatch(checkedList)
                                    selectedInboxAddresses.clear()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Text("Add ${checkedList.size} Selected Sender(s)")
                            }
                        }
                    }
                }
            }

            val filteredInbox = inboxSenders.filter {
                val q = inboxQuery.trim().lowercase()
                q.isEmpty() || it.address.lowercase().contains(q) || it.latestBody.lowercase().contains(q)
            }

            items(
                items = filteredInbox,
                key = { "inbox_${it.address}" }
            ) { preview ->
                val isChecked = selectedInboxAddresses[preview.address] == true
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            selectedInboxAddresses[preview.address] = !isChecked
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { selectedInboxAddresses[preview.address] = it }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preview.address,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = preview.latestBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item(key = "tracked_list_header") {
            Text(
                text = "Monitored Senders (${trackedSenders.size})",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (trackedSenders.isEmpty()) {
            item(key = "tracked_empty") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No senders tracked yet. Add patterns like FEDBNK, HDFCBK, or SCAPIA above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(
                items = trackedSenders,
                key = { "tracked_${it.id}" }
            ) { sender ->
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sender.displayName,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${sender.senderPattern} • ${sender.matchMode.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = sender.isActive,
                            onCheckedChange = { onToggleActive(sender) }
                        )
                        IconButton(onClick = { onDeleteSender(sender) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete sender ${sender.displayName}"
                            )
                        }
                    }
                }
            }
        }
    }
}
