package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun QueueHistorySparkline(
    points: List<QueueChartPoint>,
    selectedIndex: Int?,
    selectionKey: Any,
    onSelectedIndexChange: (Int?) -> Unit,
    onInspectingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestPoints by rememberUpdatedState(points)
    val latestOnSelected by rememberUpdatedState(onSelectedIndexChange)
    val latestOnInspecting by rememberUpdatedState(onInspectingChange)
    val shape = RoundedCornerShape(8.dp)

    Box(modifier.clip(shape).background(MonitorPalette.ChartBackground).border(1.dp, MonitorPalette.BorderSubtle, shape)) {
        Canvas(
            modifier = Modifier.fillMaxSize().pointerInput(selectionKey) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val gesturePoints = latestPoints
                    if (gesturePoints.isEmpty()) {
                        waitForUpOrCancellation()
                        return@awaitEachGesture
                    }
                    val timedOut = withTimeoutOrNull(250L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                            if (!change.pressed) return@withTimeoutOrNull false
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (dx * dx + dy * dy > viewConfiguration.touchSlop * viewConfiguration.touchSlop) {
                                return@withTimeoutOrNull false
                            }
                        }
                        false
                    }
                    if (timedOut == null) {
                        val padX = 5.dp.toPx()
                        val chartWidth = (size.width - padX * 2f).coerceAtLeast(1f)
                        fun nearestIndex(x: Float): Int {
                            if (gesturePoints.size <= 1) return 0
                            val boundedX = (x - padX).coerceIn(0f, chartWidth)
                            return (boundedX / chartWidth * (gesturePoints.size - 1)).roundToInt()
                                .coerceIn(0, gesturePoints.lastIndex)
                        }
                        latestOnSelected(nearestIndex(down.position.x))
                        latestOnInspecting(true)
                        var tracking = true
                        while (tracking) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                latestOnSelected(null)
                                latestOnInspecting(false)
                                tracking = false
                            } else {
                                latestOnSelected(nearestIndex(change.position.x))
                                change.consume()
                            }
                        }
                    }
                }
            }
        ) {
            val padX = 5.dp.toPx()
            val padY = 4.dp.toPx()
            val chartStartX = padX
            val chartWidth = (size.width - padX * 2f).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val verticalRoom = (centerY - padY).coerceAtLeast(1f)

            drawLine(
                color = MonitorPalette.BorderSubtle,
                start = Offset(chartStartX, size.height * 0.25f),
                end = Offset(chartStartX + chartWidth, size.height * 0.25f),
                strokeWidth = 0.8.dp.toPx()
            )
            drawLine(
                color = MonitorPalette.BorderSubtle,
                start = Offset(chartStartX, size.height * 0.75f),
                end = Offset(chartStartX + chartWidth, size.height * 0.75f),
                strokeWidth = 0.8.dp.toPx()
            )
            drawLine(
                color = MonitorPalette.Border.copy(alpha = 0.85f),
                start = Offset(chartStartX, centerY),
                end = Offset(chartStartX + chartWidth, centerY),
                strokeWidth = 1.dp.toPx()
            )

            if (points.size >= 2) {
                val maxMagnitude = points.maxOfOrNull { abs(it.queueVolume) } ?: 0.0
                val coordinates = points.mapIndexed { index, point ->
                    val x = chartStartX + chartWidth * index / (points.size - 1)
                    val normalized = if (maxMagnitude > 0.0) {
                        (point.queueVolume / maxMagnitude).toFloat().coerceIn(-1f, 1f)
                    } else {
                        0f
                    }
                    Offset(x, centerY - normalized * verticalRoom)
                }

                if (maxMagnitude > 0.0) {
                    val lineStroke = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                    for (i in 0 until coordinates.lastIndex) {
                        val first = coordinates[i]
                        val second = coordinates[i + 1]
                        val sampleSide = points[i].queueVolume + points[i + 1].queueVolume
                        val color = when {
                            sampleSide > 0.0 -> MonitorPalette.Green
                            sampleSide < 0.0 -> MonitorPalette.Red
                            else -> MonitorPalette.TextMuted
                        }
                        val area = Path().apply {
                            moveTo(first.x, centerY)
                            lineTo(first.x, first.y)
                            lineTo(second.x, second.y)
                            lineTo(second.x, centerY)
                            close()
                        }
                        val topY = minOf(first.y, second.y)
                        val bottomY = maxOf(first.y, second.y)
                        val fillBrush = if (sampleSide >= 0.0) {
                            Brush.verticalGradient(
                                colors = listOf(color.copy(alpha = 0.30f), color.copy(alpha = 0.02f)),
                                startY = minOf(topY, centerY),
                                endY = centerY + 0.6f
                            )
                        } else {
                            Brush.verticalGradient(
                                colors = listOf(color.copy(alpha = 0.02f), color.copy(alpha = 0.30f)),
                                startY = centerY,
                                endY = maxOf(bottomY, centerY) + 0.6f
                            )
                        }
                        drawPath(area, brush = fillBrush)
                        drawLine(color, first, second, strokeWidth = lineStroke.width, cap = StrokeCap.Round)
                    }
                    val lastColor = when {
                        points.last().queueVolume > 0.0 -> MonitorPalette.Green
                        points.last().queueVolume < 0.0 -> MonitorPalette.Red
                        else -> MonitorPalette.TextMuted
                    }
                    val last = coordinates.last()
                    drawCircle(lastColor.copy(alpha = 0.25f), radius = 4.dp.toPx(), center = last)
                    drawCircle(lastColor, radius = 2.1.dp.toPx(), center = last)
                }

                val index = selectedIndex
                if (index != null && index in coordinates.indices) {
                    val selectedPoint = coordinates[index]
                    drawLine(
                        color = MonitorPalette.Yellow.copy(alpha = 0.6f),
                        start = Offset(selectedPoint.x, 0f),
                        end = Offset(selectedPoint.x, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(MonitorPalette.ChartBackground, radius = 4.6.dp.toPx(), center = selectedPoint)
                    drawCircle(MonitorPalette.Yellow, radius = 3.1.dp.toPx(), center = selectedPoint)
                }
            } else if (points.size == 1 && selectedIndex == 0) {
                val center = Offset(chartStartX + chartWidth / 2f, centerY)
                drawLine(
                    color = MonitorPalette.Yellow.copy(alpha = 0.6f),
                    start = Offset(center.x, 0f),
                    end = Offset(center.x, size.height),
                    strokeWidth = 1.dp.toPx()
                )
                drawCircle(MonitorPalette.ChartBackground, radius = 4.6.dp.toPx(), center = center)
                drawCircle(MonitorPalette.Yellow, radius = 3.1.dp.toPx(), center = center)
            }
        }

        if (points.size < 2) {
            Text(
                text = "—",
                modifier = Modifier.align(Alignment.Center),
                color = MonitorPalette.TextDisabled,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
internal fun QueuePointTooltip(
    points: List<QueueChartPoint>,
    index: Int,
    modifier: Modifier = Modifier
) {
    val selected = points.getOrNull(index) ?: return
    val previous = points.getOrNull(index - 1)
    val selectedMagnitude = abs(selected.queueVolume)
    val previousMagnitude = previous?.let { abs(it.queueVolume) }
    val deltaPct = if (previousMagnitude != null && previousMagnitude != 0.0) {
        (selectedMagnitude - previousMagnitude) / previousMagnitude * 100.0
    } else {
        null
    }
    val status = when {
        deltaPct == null -> "—"
        deltaPct > 0.005 -> "افزایشی"
        deltaPct < -0.005 -> "کاهشی"
        else -> "بدون تغییر"
    }
    val statusColor = when {
        deltaPct == null -> MonitorPalette.TextMuted
        deltaPct > 0.005 -> MonitorPalette.Green
        deltaPct < -0.005 -> MonitorPalette.Red
        else -> MonitorPalette.TextSecondary
    }
    val dateText = WorkCalendarRepository.jalaliDateAt(selected.timestampMs).key()
    val timeText = WorkCalendarRepository.tehranDateTimeAt(selected.timestampMs)
        .format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US))
    val volumeText = String.format(Locale.US, "%,.0f", selectedMagnitude)
    val changeText = deltaPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "—"
    val shape = RoundedCornerShape(9.dp)

    Column(
        modifier = modifier.clip(shape).background(MonitorPalette.SurfaceElevated)
            .border(1.dp, MonitorPalette.Yellow.copy(alpha = 0.4f), shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$dateText · $timeText",
                modifier = Modifier.weight(1f),
                color = MonitorPalette.TextMuted,
                fontSize = 8.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "وضعیت: $status",
                color = statusColor,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "حجم صف: $volumeText",
                color = MonitorPalette.TextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "نسبت به نقطه قبل: $changeText",
                modifier = Modifier.weight(1f),
                color = statusColor,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = TextAlign.End,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
