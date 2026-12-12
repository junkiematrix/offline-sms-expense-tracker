package com.spendsense.offlinetracker.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.domain.DailySpendBucket
import com.spendsense.offlinetracker.domain.TagSpend
import com.spendsense.offlinetracker.notifications.NotificationHelper
import kotlin.math.atan2
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpendDonutChart(
    tagTotals: List<TagSpend>,
    totalSpend: Double,
    selectedTag: String?,
    onSelectTag: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeSlices = remember(tagTotals) {
        val positive = tagTotals.filter { it.amount > 0.0 }
        if (positive.size <= 5) {
            positive
        } else {
            val head = positive.take(4)
            val tail = positive.drop(4)
            val tailSum = tail.sumOf { it.amount }
            val tailPct = tail.sumOf { it.percent.toDouble() }.toFloat()
            val tailCount = tail.sumOf { it.transactionCount }
            head + TagSpend(
                tagName = "Other",
                colorHex = 0xFF79747EL,
                amount = tailSum,
                percent = tailPct,
                transactionCount = tailCount
            )
        }
    }

    val sweepProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "donutReveal"
    )

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val sliceRanges = remember(activeSlices, totalSpend) {
        var cursor = 0f
        activeSlices.map { slice ->
            val sweep = if (totalSpend > 0.0) (slice.amount / totalSpend * 360.0).toFloat() else 0f
            val range = Triple(slice, cursor, cursor + sweep)
            cursor += sweep
            range
        }
    }

    val highlighted = activeSlices.firstOrNull {
        selectedTag != null && it.tagName.equals(selectedTag, ignoreCase = true)
    }

    val summaryDescription = if (activeSlices.isEmpty()) {
        "Spending breakdown chart: no spending recorded"
    } else {
        "Spending breakdown chart: " + activeSlices.joinToString { "${it.tagName} ${it.percent.toInt()}%" }
    }

    val compactSideBySide = tagTotals.size <= 3

    val donutCanvas: @Composable () -> Unit = {
        Box(
            modifier = Modifier.size(if (compactSideBySide) 156.dp else 168.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(sliceRanges, totalSpend, selectedTag) {
                        detectTapGestures { offset ->
                            if (totalSpend <= 0.0 || sliceRanges.isEmpty()) return@detectTapGestures
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = hypot(dx, dy)
                            if (dist < size.width * 0.2f || dist > size.width * 0.5f) {
                                onSelectTag(null)
                                return@detectTapGestures
                            }
                            var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                            if (deg < 0f) deg += 360f
                            val tappedSlice = sliceRanges.firstOrNull { (_, start, end) ->
                                deg in start..end
                            }?.first
                            if (tappedSlice != null && tappedSlice.tagName != "Other") {
                                onSelectTag(tappedSlice.tagName)
                            } else {
                                onSelectTag(null)
                            }
                        }
                    }
            ) {
                val baseStroke = 24.dp.toPx()
                val inset = baseStroke / 2f + 8.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)

                if (totalSpend <= 0.0 || sliceRanges.isEmpty()) {
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = baseStroke, cap = StrokeCap.Round)
                    )
                } else {
                    val gap = if (sliceRanges.size > 1) 4f else 0f
                    sliceRanges.forEach { (slice, startDeg, endDeg) ->
                        val rawSweep = (endDeg - startDeg) * sweepProgress
                        if (rawSweep <= 0.5f) return@forEach
                        val isSelected = selectedTag != null &&
                            slice.tagName.equals(selectedTag, ignoreCase = true)
                        val isDimmed = selectedTag != null && !isSelected
                        val baseColor = Color(slice.colorHex)
                        drawArc(
                            color = if (isDimmed) baseColor.copy(alpha = 0.38f) else baseColor,
                            startAngle = -90f + startDeg,
                            sweepAngle = (rawSweep - gap).coerceAtLeast(1.5f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(
                                width = baseStroke + if (isSelected) 8f else 0f,
                                cap = StrokeCap.Round
                            )
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(
                    text = highlighted?.tagName ?: "Tags",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        highlighted != null -> "${highlighted.percent.toInt()}%"
                        activeSlices.isEmpty() -> "0%"
                        else -> "${activeSlices.size} active"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

    val legendItems = activeSlices.ifEmpty { tagTotals.take(4) }

    if (compactSideBySide) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .semantics { contentDescription = summaryDescription },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            donutCanvas()
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                legendItems.forEach { slice ->
                    DonutLegendItem(
                        label = slice.tagName,
                        amount = NotificationHelper.formatCurrency(slice.amount, "INR"),
                        percent = "${slice.percent.toInt()}%",
                        color = Color(slice.colorHex),
                        selected = selectedTag?.equals(slice.tagName, ignoreCase = true) == true,
                        onClick = {
                            if (slice.tagName != "Other") onSelectTag(slice.tagName)
                        }
                    )
                }
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .semantics { contentDescription = summaryDescription },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            donutCanvas()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                legendItems.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { slice ->
                            DonutLegendItem(
                                label = slice.tagName,
                                amount = NotificationHelper.formatCurrency(slice.amount, "INR"),
                                percent = "${slice.percent.toInt()}%",
                                color = Color(slice.colorHex),
                                selected = selectedTag?.equals(slice.tagName, ignoreCase = true) == true,
                                onClick = {
                                    if (slice.tagName != "Other") onSelectTag(slice.tagName)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DonutLegendItem(
    label: String,
    amount: String,
    percent: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(color, CircleShape)
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = amount,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = percent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun SpendStackedBarChart(
    buckets: List<DailySpendBucket>,
    tagTotals: List<TagSpend>,
    selectedTag: String?,
    modifier: Modifier = Modifier
) {
    if (buckets.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(156.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No daily activity in this timeframe yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    var selectedIndex by remember(buckets) { mutableStateOf<Int?>(null) }
    val maxTotal = (buckets.maxOfOrNull { it.total } ?: 1.0).coerceAtLeast(1.0)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val colorLookup = remember(tagTotals) {
        tagTotals.associate { it.tagName.lowercase() to Color(it.colorHex) }
    }
    val orderedTags = remember(tagTotals) { tagTotals.map { it.tagName } }

    Column(modifier = modifier.fillMaxWidth()) {
        selectedIndex?.let { idx ->
            buckets.getOrNull(idx)?.let { b ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = b.dayLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = NotificationHelper.formatCurrency(b.total, "INR"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            b.tagAmounts.entries.sortedByDescending { it.value }.forEach { (tag, amt) ->
                                val dotColor = colorLookup[tag.lowercase()]
                                    ?: MaterialTheme.colorScheme.secondary
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(dotColor, CircleShape)
                                    )
                                    Text(
                                        text = "$tag ${NotificationHelper.formatCurrency(amt, "INR")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val animatedProgress by animateFloatAsState(
            targetValue = 1f,
            animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
            label = "barGrowth"
        )

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
                .pointerInput(buckets) {
                    detectTapGestures { offset ->
                        val count = buckets.size
                        if (count == 0) return@detectTapGestures
                        val slotWidth = size.width.toFloat() / count
                        val tapped = (offset.x / slotWidth).toInt().coerceIn(0, count - 1)
                        selectedIndex = if (selectedIndex == tapped) null else tapped
                    }
                }
        ) {
            val chartHeight = size.height - 16.dp.toPx()
            val slotWidth = size.width / buckets.size.coerceAtLeast(1)
            val barWidth = (slotWidth * 0.56f).coerceIn(8.dp.toPx(), 28.dp.toPx())
            val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            val segmentGap = 2.dp.toPx()

            drawLine(
                color = gridColor,
                start = Offset(0f, chartHeight),
                end = Offset(size.width, chartHeight),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = gridColor,
                start = Offset(0f, chartHeight * 0.5f),
                end = Offset(size.width, chartHeight * 0.5f),
                strokeWidth = 0.8.dp.toPx()
            )

            buckets.forEachIndexed { index, bucket ->
                val x = index * slotWidth + (slotWidth - barWidth) / 2f
                val segments = buildList {
                    orderedTags.forEach { t ->
                        val v = bucket.amountFor(t)
                        if (v > 0.0) add(t to v)
                    }
                    bucket.tagAmounts.forEach { (k, v) ->
                        if (v > 0.0 && orderedTags.none { it.equals(k, ignoreCase = true) }) {
                            add(k to v)
                        }
                    }
                }

                var yCursor = chartHeight
                segments.forEachIndexed { segIdx, (tagName, amount) ->
                    val segHeight = ((amount / maxTotal).toFloat() * chartHeight) * animatedProgress
                    if (segHeight > 1f) {
                        val gap = if (segIdx > 0) segmentGap else 0f
                        val bottomY = (yCursor - gap).coerceAtLeast(0f)
                        val topY = (bottomY - segHeight).coerceAtLeast(0f)
                        val rawColor = colorLookup[tagName.lowercase()] ?: Color(0xFF4C57A9L)
                        val barAlpha = when {
                            selectedIndex != null && selectedIndex != index -> 0.4f
                            selectedTag != null && !selectedTag.equals(tagName, ignoreCase = true) -> 0.28f
                            else -> 1f
                        }
                        drawRoundRect(
                            color = rawColor.copy(alpha = barAlpha),
                            topLeft = Offset(x, topY),
                            size = Size(barWidth, (bottomY - topY).coerceAtLeast(1f)),
                            cornerRadius = radius
                        )
                        yCursor = topY
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val first = buckets.firstOrNull()?.dayLabel.orEmpty()
            val mid = if (buckets.size > 2) buckets[buckets.size / 2].dayLabel else ""
            val last = if (buckets.size > 1) buckets.last().dayLabel else ""
            Text(first, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (mid.isNotEmpty()) {
                Text(mid, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (last.isNotEmpty()) {
                Text(last, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
