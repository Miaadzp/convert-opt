package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import ir.miaad.optionheatmap.core.monitor.AlertKind
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun AlertBanner(
    alerts: List<AlertEntry>,
    fontSp: Float,
    durationMs: Int,
    timerActive: Boolean,
    onClearAll: () -> Unit
) {
    if (alerts.isEmpty()) return
    LazyColumn(Modifier.fillMaxWidth().background(MonitorColors.Light), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        item(key = "clear_all") {
            Row(Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("بستن همه", Modifier.clickable(onClick = onClearAll), color = MonitorColors.Accent, fontSize = 10.sp)
            }
        }
        items(alerts, key = { it.id }) { entry ->
            val full = compactText(entry)
            var shown by remember(entry.id) { mutableStateOf("") }
            LaunchedEffect(entry.id, durationMs) {
                val words = full.split(Regex("\\s+")).filter { it.isNotBlank() }
                val interval = (durationMs / words.size.coerceAtLeast(1)).coerceAtLeast(1)
                words.forEachIndexed { index, _ ->
                    shown = words.take(index + 1).joinToString(" ")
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
            Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Text(shown, color = if (entry.alert.kind == AlertKind.VOLUME_SPIKE) MonitorColors.Accent else MonitorColors.TextMain,
                        fontSize = fontSp.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    occurrenceTime(entry.alert.timeMs),
                    Modifier.padding(start = 8.dp),
                    color = MonitorColors.TextDim,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
        }
    }
    return "${a.code.value} $summary"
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
}
