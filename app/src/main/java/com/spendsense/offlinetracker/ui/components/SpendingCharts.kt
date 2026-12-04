package com.spendsense.offlinetracker.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendsense.offlinetracker.domain.DailySpendBucket
import com.spendsense.offlinetracker.notifications.NotificationHelper
import kotlin.math.atan2
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpendDonutChart(
    homeTotal: Double,
    meTotal: Double,
    homePercent: Float,
    mePercent: Float,
    modifier: Modifier = Modifier
) {
    val total = homeTotal + meTotal
    var selectedSlice by remember { mutableStateOf<String?>(null) }

    val homeTargetAngle = if (total > 0.0) (homeTotal / total * 360.0).toFloat() else 180f
    val animatedHomeAngle by animateFloatAsState(
        targetValue = homeTargetAngle,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "donutHomeAngle"
    )

    val homeStrokeExtra by animateFloatAsState(
        targetValue = if (selectedSlice == "HOME") 10f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "homeStroke"
    )
    val meStrokeExtra by animateFloatAsState(
        targetValue = if (selectedSlice == "ME") 10f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "meStroke"
    )

    val homeColor = MaterialTheme.colorScheme.primary
    val meColor = MaterialTheme.colorScheme.secondary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Spending split chart: Home ${homePercent.toInt()}%, Me ${mePercent.toInt()}%" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Box(
            modifier = Modifier.size(164.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .size(164.dp)
                    .pointerInput(animatedHomeAngle, total) {
                        detectTapGestures { offset ->
                            if (total <= 0.0) return@detectTapGestures
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = hypot(dx, dy)
                            if (dist < size.width * 0.2f || dist > size.width * 0.5f) {
                                selectedSlice = null
                                return@detectTapGestures
                            }
                            var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                            if (deg < 0f) deg += 360f
                            val tapped = if (deg <= animatedHomeAngle) "HOME" else "ME"
                            selectedSlice = if (selectedSlice == tapped) null else tapped
                        }
                    }
            ) {
                val baseStroke = 26.dp.toPx()
                val inset = baseStroke / 2f + 8.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)

                if (total <= 0.0) {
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
                    val gap = if (homeTotal > 0 && meTotal > 0) 6f else 0f
                    if (homeTotal > 0) {
                        drawArc(
                            color = homeColor,
                            startAngle = -90f,
                            sweepAngle = (animatedHomeAngle - gap).coerceAtLeast(2f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = baseStroke + homeStrokeExtra, cap = StrokeCap.Round)
                        )
                    }
                    if (meTotal > 0) {
                        drawArc(
                            color = meColor,
                            startAngle = -90f + animatedHomeAngle,
                            sweepAngle = (360f - animatedHomeAngle - gap).coerceAtLeast(2f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = baseStroke + meStrokeExtra, cap = StrokeCap.Round)
                        )
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val centerTitle = when (selectedSlice) {
                    "HOME" -> "Home"
                    "ME" -> "Me"
                    else -> "Split"
                }
                val centerValue = when (selectedSlice) {
                    "HOME" -> "${homePercent.toInt()}%"
                    "ME" -> "${mePercent.toInt()}%"
                    else -> if (total > 0) "${homePercent.toInt()}/${mePercent.toInt()}" else "0%"
                }
                Text(
                    text = centerTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = centerValue,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DonutLegendItem(
                label = "Home",
                amount = NotificationHelper.formatCurrency(homeTotal, "INR"),
                percent = "${homePercent.toInt()}%",
                color = homeColor,
                selected = selectedSlice == "HOME",
                onClick = { selectedSlice = if (selectedSlice == "HOME") null else "HOME" }
            )
            DonutLegendItem(
                label = "Me",
                amount = NotificationHelper.formatCurrency(meTotal, "INR"),
                percent = "${mePercent.toInt()}%",
                color = meColor,
                selected = selectedSlice == "ME",
                onClick = { selectedSlice = if (selectedSlice == "ME") null else "ME" }
            )
        }
    }
}

@Composable
private fun DonutLegendItem(
    label: String,
    amount: String,
    percent: String,
    color: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(color, CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = amount,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = percent,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpendStackedBarChart(
    buckets: List<DailySpendBucket>,
    modifier: Modifier = Modifier
) {
    if (buckets.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(140.dp),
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
    val homeColor = MaterialTheme.colorScheme.primary
    val meColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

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
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = b.dayLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Home ${NotificationHelper.formatCurrency(b.homeAmount, "INR")} • Me ${NotificationHelper.formatCurrency(b.meAmount, "INR")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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

            // Subtle baseline and mid-line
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
                val homeHeight = ((bucket.homeAmount / maxTotal).toFloat() * chartHeight) * animatedProgress
                val meHeight = ((bucket.meAmount / maxTotal).toFloat() * chartHeight) * animatedProgress
                val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                if (homeHeight > 1f) {
                    drawRoundRect(
                        color = if (selectedIndex == null || selectedIndex == index) homeColor else homeColor.copy(alpha = 0.45f),
                        topLeft = Offset(x, chartHeight - homeHeight),
                        size = Size(barWidth, homeHeight),
                        cornerRadius = radius
                    )
                }
                if (meHeight > 1f) {
                    val gap = if (homeHeight > 1f) 2.dp.toPx() else 0f
                    val topY = (chartHeight - homeHeight - gap - meHeight).coerceAtLeast(0f)
                    drawRoundRect(
                        color = if (selectedIndex == null || selectedIndex == index) meColor else meColor.copy(alpha = 0.45f),
                        topLeft = Offset(x, topY),
                        size = Size(barWidth, meHeight),
                        cornerRadius = radius
                    )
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
