package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import ir.miaad.optionheatmap.core.monitor.AlertKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay

@Composable
fun AlertBanner(
    alerts: List<AlertEntry>,
    fontSp: Float,
    durationMs: Int,
    timerActive: Boolean,
    onClearAll: () -> Unit
) {
    if (alerts.isEmpty()) return
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(shape).background(MonitorPalette.Surface)
            .border(1.dp, MonitorPalette.Yellow.copy(alpha = 0.28f), shape)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(MonitorPalette.Yellow))
            Spacer(Modifier.width(6.dp))
            Text("هشدارهای فعال", color = MonitorPalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier.defaultMinSize(minWidth = 18.dp, minHeight = 16.dp)
                    .clip(RoundedCornerShape(8.dp)).background(MonitorPalette.YellowSoft),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = alerts.size.toString(),
                    color = MonitorPalette.Yellow,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 5.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClearAll)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text("بستن همه", color = MonitorPalette.Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MonitorPalette.BorderSubtle))
        Column(
            Modifier.fillMaxWidth().heightIn(max = 132.dp).verticalScroll(rememberScrollState())
        ) {
            alerts.forEachIndexed { index, entry ->
                key(entry.id) {
                    val full = compactText(entry)
                    var shown by remember(entry.id) { mutableStateOf("") }
                    LaunchedEffect(entry.id, durationMs) {
                        val words = full.split(Regex("\\s+")).filter { it.isNotBlank() }
                        val interval = (durationMs / words.size.coerceAtLeast(1)).coerceAtLeast(1)
                        words.forEachIndexed { wordIndex, _ ->
                            shown = words.take(wordIndex + 1).joinToString(" ")
                            delay(interval.toLong())
                        }
                    }
                    LaunchedEffect(entry.id, timerActive) {
                        if (timerActive) {
                            val remaining = AlertCenter.startTimer(entry.id)
                            if (remaining != null) {
                                try {
                                    delay(remaining)
                                    AlertCenter.expire(entry.id)
                                } finally {
                                    AlertCenter.pauseTimer(entry.id)
                                }
                            }
                        }
                    }
                    val kindColor = alertKindColor(entry.alert.kind)
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(22.dp).clip(CircleShape)
                                    .background(kindColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                AlertKindGlyph(
                                    kind = entry.alert.kind,
                                    color = kindColor,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                Text(
                                    text = shown,
                                    color = if (entry.alert.kind == AlertKind.VOLUME_SPIKE) {
                                        MonitorPalette.Yellow
                                    } else {
                                        MonitorPalette.TextPrimary
                                    },
                                    fontSize = fontSp.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = occurrenceTime(entry.alert.timeMs),
                                color = MonitorPalette.TextMuted,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                        if (index < alerts.lastIndex) {
                            Box(
                                Modifier.fillMaxWidth().padding(start = 40.dp).height(1.dp)
                                    .background(MonitorPalette.BorderSubtle)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun alertKindColor(kind: AlertKind): Color = when (kind) {
    AlertKind.VOLUME_SPIKE -> MonitorPalette.Yellow
    AlertKind.QUEUE_BUY_DROP, AlertKind.QUEUE_SELL_DROP -> MonitorPalette.Red
    AlertKind.QUEUE_GONE -> MonitorPalette.TextSecondary
}

@Composable
private fun AlertKindGlyph(kind: AlertKind, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.7.dp.toPx()
        when (kind) {
            AlertKind.VOLUME_SPIKE -> {
                drawLine(color, Offset(0.20f * w, 0.86f * h), Offset(0.20f * w, 0.56f * h), stroke, StrokeCap.Round)
                drawLine(color, Offset(0.50f * w, 0.86f * h), Offset(0.50f * w, 0.36f * h), stroke, StrokeCap.Round)
                drawLine(color, Offset(0.80f * w, 0.86f * h), Offset(0.80f * w, 0.16f * h), stroke, StrokeCap.Round)
            }
            AlertKind.QUEUE_BUY_DROP, AlertKind.QUEUE_SELL_DROP -> {
                drawLine(color, Offset(0.50f * w, 0.12f * h), Offset(0.50f * w, 0.86f * h), stroke, StrokeCap.Round)
                drawLine(color, Offset(0.20f * w, 0.58f * h), Offset(0.50f * w, 0.88f * h), stroke, StrokeCap.Round)
                drawLine(color, Offset(0.80f * w, 0.58f * h), Offset(0.50f * w, 0.88f * h), stroke, StrokeCap.Round)
            }
            AlertKind.QUEUE_GONE -> {
                drawLine(color, Offset(0.18f * w, 0.50f * h), Offset(0.82f * w, 0.50f * h), stroke, StrokeCap.Round)
            }
        }
    }
}

private fun occurrenceTime(timeMs: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Tehran")
    }.format(Date(timeMs))

private fun compactText(entry: AlertEntry): String {
    val a = entry.alert
    val raw = a.text
    val summary = when (a.kind) {
        AlertKind.QUEUE_BUY_DROP, AlertKind.QUEUE_SELL_DROP -> {
            val side = if (a.kind == AlertKind.QUEUE_BUY_DROP) "خرید" else "فروش"
            val pct = Regex("([0-9]+(?:\\.[0-9]+)?)%").find(raw)?.value.orEmpty()
            val volumes = Regex("\\(([^()]*)\\)").find(raw)?.groupValues?.getOrNull(1).orEmpty()
            "${a.symbol}: افت صف $side $pct ($volumes)"
        }
        AlertKind.QUEUE_GONE -> {
            val side = Regex("صف (خرید|فروش)").find(raw)?.groupValues?.getOrNull(1) ?: ""
            val old = Regex("قبلاً ([^)]+)").find(raw)?.groupValues?.getOrNull(1).orEmpty()
            "${a.symbol}: صف $side حذف شد ($old)"
        }
        AlertKind.VOLUME_SPIKE -> {
            val multiple = Regex("([0-9]+(?:\\.[0-9]+)?) برابر").find(raw)?.groupValues?.getOrNull(1).orEmpty()
            val volumes = Regex("\\(([^()]*)\\)").find(raw)?.groupValues?.getOrNull(1)
                ?.replace(" سهم در برابر ", " در برابر ").orEmpty()
            "${a.symbol}: جهش حجم ${multiple}x ($volumes)"
        }
    }
    return "${a.code.value} $summary"
}
