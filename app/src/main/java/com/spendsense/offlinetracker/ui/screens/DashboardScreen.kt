package com.spendsense.offlinetracker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.TagColors
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.domain.SpendingSummary
import com.spendsense.offlinetracker.domain.TagSpend
import com.spendsense.offlinetracker.domain.TimeframeFilter
import com.spendsense.offlinetracker.notifications.NotificationHelper
import com.spendsense.offlinetracker.ui.DashboardFilterState
import com.spendsense.offlinetracker.ui.components.SpendDonutChart
import com.spendsense.offlinetracker.ui.components.SpendStackedBarChart
import com.spendsense.offlinetracker.ui.components.tagColorFor
import com.spendsense.offlinetracker.ui.components.tagIconFor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    summary: SpendingSummary,
    tags: List<ExpenseTag>,
    filterState: DashboardFilterState,
    pendingTransactions: List<TransactionRecord>,
    onSelectTimeframe: (TimeframeFilter) -> Unit,
    onCustomDateRangeSelected: (Long, Long) -> Unit,
    onSelectTagFilter: (String?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenPendingQueue: () -> Unit,
    onRetagRecord: (TransactionRecord, String) -> Unit,
    onDeleteRecord: (TransactionRecord) -> Unit,
    onOpenTestParser: () -> Unit,
    onNavigateToSenders: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDateRangeDialog by remember { mutableStateOf(false) }
    var fabExpanded by remember { mutableStateOf(false) }
    var chartTab by remember { mutableIntStateOf(0) } // 0 = Breakdown, 1 = Daily Trend

    BackHandler(enabled = fabExpanded) {
        fabExpanded = false
    }

    val animatedTotal by animateFloatAsState(
        targetValue = summary.totalSpend.toFloat(),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "totalSpendAnim"
    )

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

    val colorMap = remember(effectiveTags, summary.tagTotals) {
        val map = mutableMapOf<String, Long>()
        effectiveTags.forEach { map[it.name.lowercase()] = it.colorHex }
        summary.tagTotals.forEach { map.putIfAbsent(it.tagName.lowercase(), it.colorHex) }
        map
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Pending Review Pill Banner
            if (pendingTransactions.isNotEmpty()) {
                item(key = "pending_banner") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onOpenPendingQueue)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(MaterialTheme.colorScheme.tertiary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = "Pending review",
                                    tint = MaterialTheme.colorScheme.onTertiary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${pendingTransactions.size} transaction(s) awaiting confirmation",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Tap to assign a tag (${effectiveTags.take(3).joinToString { it.name }}...) or Ignore",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Open confirmation",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            // Expressive Timeframe ButtonGroup
            item(key = "timeframe_selector") {
                ButtonGroup(
                    modifier = Modifier.fillMaxWidth(),
                    overflowIndicator = { menuState ->
                        ButtonGroupDefaults.OverflowIndicator(menuState = menuState)
                    }
                ) {
                    TimeframeFilter.entries.forEach { tf ->
                        toggleableItem(
                            weight = 1f,
                            checked = filterState.timeframe == tf,
                            onCheckedChange = { checked ->
                                if (checked || tf == TimeframeFilter.CUSTOM) {
                                    if (tf == TimeframeFilter.CUSTOM) {
                                        showDateRangeDialog = true
                                    } else {
                                        onSelectTimeframe(tf)
                                    }
                                }
                            },
                            label = tf.label
                        )
                    }
                }
            }

            // Hero KPI + Adaptive Multi-Tag Strip
            item(key = "hero_kpis") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(30.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(22.dp)) {
                            Text(
                                text = "Total Confirmed Spend • ${filterState.timeframe.label}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = NotificationHelper.formatCurrency(animatedTotal.toDouble(), "INR"),
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(4.dp))
                            val activeTagCount = summary.tagTotals.count { it.amount > 0.0 }
                            Text(
                                text = "${summary.transactionCount} confirmed txn(s) • $activeTagCount/${summary.tagTotals.size.coerceAtLeast(2)} tags with spend",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            )
                        }
                    }

                    val displayedTagCards = summary.tagTotals
                    if (displayedTagCards.size <= 2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            displayedTagCards.forEach { tagSpend ->
                                val isSelected = filterState.selectedTagFilter?.equals(tagSpend.tagName, ignoreCase = true) == true
                                TagKpiCard(
                                    tagSpend = tagSpend,
                                    isSelected = isSelected,
                                    onClick = { onSelectTagFilter(tagSpend.tagName) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Spend by Tag (${displayedTagCards.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (filterState.selectedTagFilter != null) {
                                TextButton(onClick = { onSelectTagFilter(null) }) {
                                    Text("Show All")
                                }
                            } else {
                                Text(
                                    text = "Tap a tag to filter",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(end = 4.dp)
                        ) {
                            items(
                                items = displayedTagCards,
                                key = { it.tagName.lowercase() }
                            ) { tagSpend ->
                                val isSelected = filterState.selectedTagFilter?.equals(tagSpend.tagName, ignoreCase = true) == true
                                TagKpiCard(
                                    tagSpend = tagSpend,
                                    isSelected = isSelected,
                                    onClick = { onSelectTagFilter(tagSpend.tagName) },
                                    modifier = Modifier.width(154.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Organized Switchable Analytics Card (Donut Breakdown vs Daily Trend)
            item(key = "analytics_card") {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ButtonGroup(
                            modifier = Modifier.fillMaxWidth(),
                            overflowIndicator = { menuState ->
                                ButtonGroupDefaults.OverflowIndicator(menuState = menuState)
                            }
                        ) {
                            toggleableItem(
                                weight = 1f,
                                checked = chartTab == 0,
                                onCheckedChange = { if (it) chartTab = 0 },
                                label = "Tag Breakdown"
                            )
                            toggleableItem(
                                weight = 1f,
                                checked = chartTab == 1,
                                onCheckedChange = { if (it) chartTab = 1 },
                                label = "Daily Trend"
                            )
                        }

                        AnimatedContent(
                            targetState = chartTab,
                            label = "chartTabAnim"
                        ) { tab ->
                            if (tab == 0) {
                                Column {
                                    Text(
                                        text = "Tap a slice or legend item to filter & highlight",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    SpendDonutChart(
                                        tagTotals = summary.tagTotals,
                                        totalSpend = summary.totalSpend,
                                        selectedTag = filterState.selectedTagFilter,
                                        onSelectTag = onSelectTagFilter
                                    )
                                }
                            } else {
                                Column {
                                    Text(
                                        text = "Daily stacked spending across tags (tap a bar for details)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    SpendStackedBarChart(
                                        buckets = summary.dailySeries,
                                        tagTotals = summary.tagTotals,
                                        selectedTag = filterState.selectedTagFilter
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Top Merchants Section with Scrollable Tag Chips
            item(key = "top_merchants") {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "Top Recipients & Merchants",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "all_tags") {
                                FilterChip(
                                    selected = filterState.selectedTagFilter == null,
                                    onClick = { onSelectTagFilter(null) },
                                    label = { Text("All") }
                                )
                            }
                            items(
                                items = summary.tagTotals,
                                key = { "chip_${it.tagName.lowercase()}" }
                            ) { tag ->
                                val selected = filterState.selectedTagFilter?.equals(tag.tagName, ignoreCase = true) == true
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectTagFilter(tag.tagName) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(Color(tag.colorHex), CircleShape)
                                        )
                                    },
                                    label = { Text(tag.tagName) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (summary.topMerchants.isEmpty()) {
                            Text(
                                text = "No merchants recorded for this filter.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                summary.topMerchants.forEachIndexed { idx, merchant ->
                                    val topTag = merchant.primaryTagName
                                    val dotColorHex = topTag?.let { colorMap[it.lowercase()] }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "${idx + 1}",
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = merchant.merchantName,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "${merchant.transactionCount} txn(s)",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (topTag != null && dotColorHex != null) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .background(Color(dotColorHex), CircleShape)
                                                    )
                                                    Text(
                                                        text = topTag,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = NotificationHelper.formatCurrency(merchant.totalAmount, "INR"),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Transaction Ledger Header + Search
            item(key = "ledger_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Confirmed Transaction Ledger",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        filterState.selectedTagFilter?.let { active ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { onSelectTagFilter(null) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = active,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear tag filter",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = filterState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search merchant, tag, sender, or amount...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            AnimatedVisibility(visible = filterState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (summary.filteredTransactions.isEmpty()) {
                item(key = "ledger_empty") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "No confirmed expenses yet",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Add tracked senders or run the Test SMS Parser from the action button to decode your first transaction.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = summary.filteredTransactions,
                    key = { it.id }
                ) { record ->
                    val tagLabel = record.resolvedTagName()
                    val colorHex = colorMap[tagLabel.lowercase()] ?: TagColors.fallbackColorFor(tagLabel)
                    LedgerTransactionCard(
                        record = record,
                        tagLabel = tagLabel,
                        tagColor = Color(colorHex),
                        availableTags = effectiveTags,
                        onRetag = { chosenTag -> onRetagRecord(record, chosenTag) },
                        onDelete = { onDeleteRecord(record) }
                    )
                }
            }
        }

        // Expressive FloatingActionButtonMenu for contextual actions
        FloatingActionButtonMenu(
            expanded = fabExpanded,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            button = {
                ToggleFloatingActionButton(
                    checked = fabExpanded,
                    onCheckedChange = { fabExpanded = it }
                ) {
                    Icon(
                        imageVector = if (fabExpanded) Icons.Rounded.Close else Icons.Rounded.Add,
                        contentDescription = if (fabExpanded) "Close actions menu" else "Open actions menu"
                    )
                }
            }
        ) {
            FloatingActionButtonMenuItem(
                onClick = {
                    fabExpanded = false
                    onOpenTestParser()
                },
                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                text = { Text("Test SMS Parser") }
            )
            FloatingActionButtonMenuItem(
                onClick = {
                    fabExpanded = false
                    onNavigateToSenders()
                },
                icon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null) },
                text = { Text("Add Sender") }
            )
        }
    }

    if (showDateRangeDialog) {
        val dateRangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = filterState.customStartMillis,
            initialSelectedEndDateMillis = filterState.customEndMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDateRangeDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val start = dateRangeState.selectedStartDateMillis
                        val end = dateRangeState.selectedEndDateMillis ?: start
                        if (start != null && end != null) {
                            onCustomDateRangeSelected(start, end)
                        }
                        showDateRangeDialog = false
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDateRangeDialog = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DateRangePicker(
                state = dateRangeState,
                modifier = Modifier.height(420.dp)
            )
        }
    }
}

@Composable
private fun TagKpiCard(
    tagSpend: TagSpend,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = Color(tagSpend.colorHex)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (isSelected) {
            accent.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = if (isSelected) BorderStroke(1.5.dp, accent) else null,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = tagIconFor(tagSpend.tagName),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = tagSpend.tagName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = NotificationHelper.formatCurrency(tagSpend.amount, "INR"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${tagSpend.percent.toInt()}% • ${tagSpend.transactionCount} txn",
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LedgerTransactionCard(
    record: TransactionRecord,
    tagLabel: String,
    tagColor: Color,
    availableTags: List<ExpenseTag>,
    onRetag: (String) -> Unit,
    onDelete: () -> Unit
) {
    var showTagMenu by remember { mutableStateOf(false) }
    val dateLabel = remember(record.timestamp) {
        SimpleDateFormat("dd MMM • hh:mm a", Locale.getDefault()).format(Date(record.timestamp))
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = tagColor.copy(alpha = 0.16f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = tagIconFor(tagLabel),
                        contentDescription = tagLabel,
                        tint = tagColor
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.recipient,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${record.senderId} • $dateLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = NotificationHelper.formatCurrency(record.amount, record.currency),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = tagColor.copy(alpha = 0.16f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { showTagMenu = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .background(tagColor, CircleShape)
                                )
                                Text(
                                    text = tagLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Change tag",
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showTagMenu,
                            onDismissRequest = { showTagMenu = false }
                        ) {
                            availableTags.forEach { tag ->
                                val itemColor = tagColorFor(tag.colorHex)
                                DropdownMenuItem(
                                    text = { Text(tag.name) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .background(itemColor, CircleShape)
                                        )
                                    },
                                    onClick = {
                                        showTagMenu = false
                                        onRetag(tag.name)
                                    }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete transaction",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
