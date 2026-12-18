package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import java.time.format.DateTimeFormatter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object MonitorColors {
    val Dark = Color(0xFF1F2630)
    val Light = Color(0xFF29313C)
    val Up = Color(0xFF2EBB84)
    val Down = Color(0xFFF2475F)
    val TextMain = Color(0xFFE6EAF0)
    val TextDim = Color(0xFF8A94A3)
    val Neutral = Color(0xFF3A4452)
    val Accent = Color(0xFFF5C84C)
    val Spark = Color(0xFF8EA0B5)
}

enum class QueueState { BUY, SELL, NONE }

data class QueueChartPoint(
    val timestampMs: Long,
    val queueVolume: Double
)

data class MonitorRow(
    val symbol: String,
    val insCode: String = "",
    val changePct: Double,
    val price: Long,
    val queueState: QueueState,
    val queueVolume: Double,
    val queueChangePct: Double?,
    val volumeRatio: Double?,
    val tradable: Boolean?,
    val spark: List<Float>,
    val queueHistory: List<QueueChartPoint> = emptyList(),
    val priceStatusText: String = "",
    val queueStatusText: String = "",
    val limitsStatusText: String = "",
    val analysisTimeText: String = ""
)

private fun fmtPrice(v: Long): String = String.format(Locale.US, "%,d", v)
private fun fmtShort(n: Double): String = when {
    n >= 1e9 -> String.format(Locale.US, "%.2fB", n / 1e9)
    n >= 1e6 -> String.format(Locale.US, "%.2fM", n / 1e6)
    n >= 1e3 -> String.format(Locale.US, "%.1fK", n / 1e3)
    else -> String.format(Locale.US, "%d", n.toLong())
}
private fun fmtSigned(v: Double): String =
    if (abs(v) < 0.005) "0.00%" else String.format(Locale.US, "%+.2f%%", v)
private fun fmtQueueChange(v: Double): String =
    if (abs(v) < 0.05) "0.0%" else String.format(Locale.US, "%+.1f%%", v)

private const val W_SYM = 1.15f
private const val W_CHG = 1.25f
private const val W_PRICE = 1.15f
private const val W_STATE = 1.35f
private const val W_QVOL = 1.0f
private const val W_QCHG = 1.0f
private const val W_RATIO = 1.0f
private const val W_SPARK = 1.4f

@Composable
fun MonitorScreen(
    rows: List<MonitorRow> = emptyList(),
    alerts: List<AlertEntry> = emptyList(),
    alertFontSp: Float = 10f,
    animationDurationMs: Int = 1_500,
    timerActive: Boolean = false,
    onClearAllAlerts: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    onSymbolLongPress: (MonitorRow) -> Unit = {},
    feedbackMasterEnabled: Boolean = true,
    onFeedbackMasterChange: (Boolean) -> Unit = {},
    onWatchlistClick: () -> Unit = {}
) {
    Column(Modifier.fillMaxSize().background(MonitorColors.Dark)) {
        TopBar(feedbackMasterEnabled, onFeedbackMasterChange, onSettingsClick, onHistoryClick, onWatchlistClick)
        AlertBanner(alerts, alertFontSp, animationDurationMs, timerActive, onClearAllAlerts)
        HeaderRow()
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("در انتظار دریافت داده از TSETMC...", color = MonitorColors.TextDim)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(rows, key = { _, row -> row.insCode.ifBlank { row.symbol } }) { index, row ->
                    MonitorRowView(row, striped = index % 2 == 1, onLongPress = { onSymbolLongPress(row) })
                }
            }
        }
    }
}

@Composable
private fun TopBar(
    feedbackMasterEnabled: Boolean,
    onFeedbackMasterChange: (Boolean) -> Unit,
    onSettingsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onWatchlistClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(10.dp)).background(MonitorColors.Light)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            CheckLine("صدا/لرزش", feedbackMasterEnabled, onFeedbackMasterChange)
        }
        TopButton("تنظیمات", accent = true, onClick = onSettingsClick)
        TopButton("فهرست هشدارها", onClick = onHistoryClick)
        TopButton("ساختار رصد", onClick = {})
        TopButton("واچ‌لیست", onClick = onWatchlistClick)
    }
}

@Composable
private fun CheckLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(15.dp).clip(RoundedCornerShape(3.dp))
                .background(if (checked) MonitorColors.Accent else MonitorColors.Neutral),
            contentAlignment = Alignment.Center
        ) {
            if (checked) Text("✓", color = MonitorColors.Dark, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Text(label, color = MonitorColors.TextMain, fontSize = 11.sp)
    }
}

@Composable
private fun TopButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (accent) MonitorColors.Accent else MonitorColors.Light)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (accent) MonitorColors.Dark else MonitorColors.TextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HeaderRow() {
    Row(
        Modifier.fillMaxWidth().background(MonitorColors.Dark).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeaderCell("نماد", W_SYM); HeaderCell("تغییر", W_CHG); HeaderCell("قیمت", W_PRICE)
        HeaderCell("وضعیت", W_STATE); HeaderCell("حجم صف", W_QVOL); HeaderCell("تغییر صف", W_QCHG)
        HeaderCell("حجم/میانگین", W_RATIO); HeaderCell("نمودار", W_SPARK)
    }
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(MonitorColors.Light))
}

@Composable
private fun RowScope.HeaderCell(text: String, weight: Float) {
    Box(Modifier.weight(weight), contentAlignment = Alignment.Center) {
        Text(text, color = MonitorColors.TextDim, fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}
@Composable
private fun RowScope.Cell(weight: Float, content: @Composable () -> Unit) {
    Box(Modifier.weight(weight), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun MonitorRowView(row: MonitorRow, striped: Boolean, onLongPress: () -> Unit) {
    val bg = if (striped) MonitorColors.Light else MonitorColors.Dark
    var chartInspecting by remember(row.insCode) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().pointerInput(row.insCode) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val timedOut = withTimeoutOrNull(2_000L) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) return@withTimeoutOrNull false
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (dx * dx + dy * dy > viewConfiguration.touchSlop * viewConfiguration.touchSlop) {
                            return@withTimeoutOrNull false
                        }
                    }
                    false
                } == null
                if (timedOut) {
                    if (!chartInspecting) onLongPress()
                    waitForUpOrCancellation()
                }
            }
        }.background(bg).padding(horizontal = 6.dp, vertical = 9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Cell(W_SYM) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.symbol, color = MonitorColors.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (row.tradable != null) {
                        Spacer(Modifier.width(4.dp))
                        Dot(if (row.tradable) MonitorColors.Up else MonitorColors.Down, 7)
                    }
                }
            }
            Cell(W_CHG) { ChangeChip(row.changePct) }
        Cell(W_PRICE) { Text(fmtPrice(row.price), color = MonitorColors.TextMain, fontSize = 12.sp, maxLines = 1) }
        Cell(W_STATE) { QueueStateView(row.queueState) }
        Cell(W_QVOL) {
            Text(if (row.queueState == QueueState.NONE) "—" else fmtShort(row.queueVolume), color = MonitorColors.TextMain, fontSize = 11.sp, maxLines = 1)
        }
        Cell(W_QCHG) {
            val q = row.queueChangePct
            if (row.queueState == QueueState.NONE || q == null) Text("—", color = MonitorColors.TextDim, fontSize = 11.sp)
            else Text(fmtQueueChange(q), color = if (q < 0) MonitorColors.Down else MonitorColors.TextMain, fontSize = 11.sp, maxLines = 1)
        }
        Cell(W_RATIO) {
            val r = row.volumeRatio
            Text(if (r == null) "—" else String.format(Locale.US, "x%.1f", r),
                color = if (r != null && r >= 3.0) MonitorColors.Down else MonitorColors.TextMain, fontSize = 11.sp, maxLines = 1)
        }
            Cell(W_SPARK) {
                QueueHistorySparkline(
                    row = row,
                    modifier = Modifier.fillMaxWidth().height(26.dp),
                    onInspectingChange = { chartInspecting = it }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusLabel("قیمت", row.priceStatusText)
            StatusLabel("صف", row.queueStatusText)
            StatusLabel("حدود", row.limitsStatusText)
        }
        Text(
            text = row.analysisTimeText,
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
            color = MonitorColors.TextDim,
            fontSize = 9.sp,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun StatusLabel(label: String, status: String) {
    val color = when (status) {
        "تازه" -> MonitorColors.Up
        "قدیمی" -> MonitorColors.Accent
        "خطا" -> MonitorColors.Down
        else -> MonitorColors.TextDim
    }
    Row(Modifier.padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$label:", color = MonitorColors.TextDim, fontSize = 9.sp)
        Spacer(Modifier.width(3.dp))
        Text(status.ifBlank { "انتظار" }, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Dot(color: Color, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(color))
}
@Composable
private fun ChangeChip(pct: Double) {
    val color = when { pct > 0.005 -> MonitorColors.Up; pct < -0.005 -> MonitorColors.Down; else -> MonitorColors.Neutral }
    Box(Modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 5.dp, vertical = 3.dp)) {
        Text(fmtSigned(pct), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
@Composable
private fun QueueStateView(state: QueueState) {
    when (state) {
        QueueState.BUY -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("صف خرید", color = MonitorColors.Up, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(4.dp)); Dot(MonitorColors.Up, 6)
        }
        QueueState.SELL -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("صف فروش", color = MonitorColors.Down, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(4.dp)); Dot(MonitorColors.Down, 6)
        }
        QueueState.NONE -> Text("—", color = MonitorColors.TextDim, fontSize = 11.sp)
    }
}
@Composable
private fun QueueHistorySparkline(
    row: MonitorRow,
    modifier: Modifier = Modifier,
    onInspectingChange: (Boolean) -> Unit
) {
    var selectedIndex by remember(row.insCode) { mutableStateOf<Int?>(null) }
    val latestPoints by rememberUpdatedState(row.queueHistory)
    val density = LocalDensity.current
    val points = row.queueHistory
    val selected = selectedIndex?.let(points::getOrNull)
    val previous = selectedIndex?.let { points.getOrNull(it - 1) }
    val selectedMagnitude = selected?.queueVolume?.let(::abs)
    val previousMagnitude = previous?.queueVolume?.let(::abs)
    val deltaPct = if (selectedMagnitude != null && previousMagnitude != null && previousMagnitude != 0.0) {
        (selectedMagnitude - previousMagnitude) / previousMagnitude * 100.0
    } else null
    val status = when {
        deltaPct == null -> "—"
        deltaPct > 0.005 -> "افزایشی"
        deltaPct < -0.005 -> "کاهشی"
        else -> "بدون تغییر"
    }
    val statusColor = when {
        deltaPct == null -> MonitorColors.TextDim
        deltaPct > 0.005 -> MonitorColors.Up
        deltaPct < -0.005 -> MonitorColors.Down
        else -> MonitorColors.TextDim
    }

    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(row.insCode) {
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
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: return@withTimeoutOrNull false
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
                        fun nearestIndex(x: Float): Int {
                            if (gesturePoints.size <= 1 || size.width <= 0) return 0
                            val chartStartX = size.width * 0.02f
                            val chartWidth = size.width - chartStartX
                            val boundedX = (x - chartStartX).coerceIn(0f, chartWidth)
                            return (boundedX / chartWidth * (gesturePoints.size - 1))
                                .roundToInt().coerceIn(0, gesturePoints.lastIndex)
                        }
                        selectedIndex = nearestIndex(down.position.x)
                        onInspectingChange(true)
                        var tracking = true
                        while (tracking) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                selectedIndex = null
                                onInspectingChange(false)
                                tracking = false
                            } else {
                                selectedIndex = nearestIndex(change.position.x)
                                change.consume()
                            }
                        }
                    }
                }
            }
        ) {
            val w = size.width
            val h = size.height
            val chartStartX = w * 0.02f
            val chartWidth = w - chartStartX
            val centerY = h / 2f
            val verticalRoom = (h / 2f - 2f).coerceAtLeast(1f)
            val maxMagnitude = points.maxOfOrNull { abs(it.queueVolume) } ?: 0.0
            drawLine(MonitorColors.TextDim.copy(alpha = 0.55f), Offset(chartStartX, centerY), Offset(w, centerY), strokeWidth = 1f)

            if (points.size >= 2 && maxMagnitude > 0.0) {
                val coordinates = points.mapIndexed { index, point ->
                    val x = chartStartX + chartWidth * index / (points.size - 1)
                    val normalized = (point.queueVolume / maxMagnitude).toFloat().coerceIn(-1f, 1f)
                    Offset(x, centerY - normalized * verticalRoom)
                }

                for (i in 0 until coordinates.lastIndex) {
                    val first = coordinates[i]
                    val second = coordinates[i + 1]
                    val sampleSide = points[i].queueVolume + points[i + 1].queueVolume
                    val color = when {
                        sampleSide > 0.0 -> MonitorColors.Up
                        sampleSide < 0.0 -> MonitorColors.Down
                        else -> MonitorColors.TextDim
                    }
                    val area = Path().apply {
                        moveTo(first.x, centerY)
                        lineTo(first.x, first.y)
                        lineTo(second.x, second.y)
                        lineTo(second.x, centerY)
                        close()
                    }
                    drawPath(area, color.copy(alpha = 0.18f))
                    drawLine(color, first, second, strokeWidth = 2.2f, cap = StrokeCap.Round)
                }
            }

            val index = selectedIndex
            if (index != null && points.isNotEmpty()) {
                val x = if (points.size <= 1) chartStartX + chartWidth / 2f else chartStartX + chartWidth * index / (points.size - 1)
                val value = points[index].queueVolume
                val y = if (maxMagnitude <= 0.0) centerY
                    else centerY - (value / maxMagnitude).toFloat().coerceIn(-1f, 1f) * verticalRoom
                drawLine(MonitorColors.Accent, Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f)
                drawCircle(MonitorColors.Accent, radius = 3.5f, center = Offset(x, y))
            }
        }

        if (selected != null) {
            val jalali = WorkCalendarRepository.jalaliDateAt(selected.timestampMs)
            val dateText = jalali.key()
            val timeText = WorkCalendarRepository.tehranDateTimeAt(selected.timestampMs)
                .format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US))
            val volumeText = String.format(Locale.US, "%,.0f", abs(selected.queueVolume))
            val changeText = deltaPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "—"
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(with(density) { (-218).dp.roundToPx() }, with(density) { (-92).dp.roundToPx() }),
                properties = PopupProperties(focusable = false)
            ) {
                Column(
                    Modifier.width(210.dp).clip(RoundedCornerShape(8.dp))
                        .background(MonitorColors.Light).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("تاریخ: $dateText", color = MonitorColors.TextMain, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("ساعت: $timeText", color = MonitorColors.TextMain, fontSize = 11.sp)
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(MonitorColors.Neutral))
                    Text("حجم صف: $volumeText", color = MonitorColors.TextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("تغییر نسبت به نقطه قبل: ", color = MonitorColors.TextDim, fontSize = 10.sp)
                        Text(changeText, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("وضعیت: $status", color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
