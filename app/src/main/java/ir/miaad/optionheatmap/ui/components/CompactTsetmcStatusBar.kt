package ir.miaad.optionheatmap.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticHealthLevel
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticStatusCenter
import ir.miaad.optionheatmap.core.monitor.MonitorSymbolSnapshot
import ir.miaad.optionheatmap.core.network.ApiTrafficStats
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.monitoroption.MonitorColors
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay

@Composable
private fun CompactStatusLabel(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSizeSp: Int = 9,
    lineHeightSp: Int = 11,
    maxLines: Int = 2,
    softWrap: Boolean = true,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSizeSp.sp,
        lineHeight = lineHeightSp.sp,
        textAlign = TextAlign.Center,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = TextOverflow.Visible
    )
}

@Composable
fun CompactTsetmcStatusBar(
    snapshots: List<MonitorSymbolSnapshot>,
    onOpenDoctor: () -> Unit
) {
    val connection by ConnectionRecoveryController.status.collectAsStateWithLifecycle()
    val traffic by ApiTrafficStats.stats.collectAsStateWithLifecycle()
    val diagnosticStatus by DiagnosticStatusCenter.status.collectAsStateWithLifecycle()
    var clockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            clockMs = System.currentTimeMillis()
        }
    }

    val tehranNow = Instant.ofEpochMilli(clockMs).atZone(ZoneId.of("Asia/Tehran"))
    val tradingDate = WorkCalendarRepository.jalaliDateAt(clockMs)
    val marketLabel = when {
        WorkCalendarRepository.isMarketWindowOpen(tehranNow) -> "بازار باز"
        WorkCalendarRepository.isTradingDay(tradingDate) -> "خارج از ساعت"
        else -> "تعطیل"
    }
    val connectionLabel = when (connection.phase) {
        ConnectionRecoveryPhase.CONNECTED, ConnectionRecoveryPhase.RECOVERED -> "متصل"
        ConnectionRecoveryPhase.DEVICE_OFFLINE -> "قطع"
        ConnectionRecoveryPhase.RETRYING, ConnectionRecoveryPhase.STARTING,
        ConnectionRecoveryPhase.VERIFYING -> "در حال تلاش"
        ConnectionRecoveryPhase.STOPPED -> "خاموش"
    }
    val healthColor = when (diagnosticStatus.level) {
        DiagnosticHealthLevel.GOOD -> Color(0xFF35C878)
        DiagnosticHealthLevel.DELAYED -> Color(0xFFFFC247)
        DiagnosticHealthLevel.BROKEN -> Color(0xFFE34B4B)
        DiagnosticHealthLevel.STOPPED -> Color.Black
    }
    val lastTradeTimestampMs = snapshots.mapNotNull { it.price?.lastTradeAtMs }.maxOrNull()
    val timeLabel = lastTradeTimestampMs?.let { timestamp ->
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tehran")
        }.format(Date(timestamp))
    } ?: "--:--:--"
    val trafficLabel =
        "(${String.format(Locale.US, "%.1f", traffic.receivedBodyBytes / 1024.0)}KB / ${traffic.requestCount})"
    val connectionColor = when (connection.phase) {
        ConnectionRecoveryPhase.CONNECTED, ConnectionRecoveryPhase.RECOVERED -> MonitorColors.Accent
        ConnectionRecoveryPhase.DEVICE_OFFLINE, ConnectionRecoveryPhase.RETRYING -> Color(0xFFFFB74D)
        else -> MonitorColors.TextDim
    }
    val marketColor = if (marketLabel == "بازار باز") MonitorColors.Accent else Color(0xFFFFD166)

    Row(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .background(Color(0xFF102A43), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.End
        ) {
            CompactStatusLabel(
                text = "◉ $connectionLabel",
                color = connectionColor,
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
            CompactStatusLabel(
                text = "● $marketLabel",
                color = marketColor,
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
        }
        Column(
            modifier = Modifier.weight(1.15f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CompactStatusLabel(
                text = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Tehran")
                }.format(Date(clockMs)),
                color = Color(0xFF8CC8FF),
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(onClick = onOpenDoctor)
            ) {
                Box(Modifier.size(6.dp).background(healthColor, CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(
                    "status",
                    color = Color.White,
                    fontSize = 7.sp,
                    lineHeight = 7.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        Column(
            modifier = Modifier.weight(1.4f),
            horizontalAlignment = Alignment.Start
        ) {
            CompactStatusLabel(
                text = "◷ $timeLabel",
                color = Color(0xFF8CC8FF),
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
            CompactStatusLabel(
                text = trafficLabel,
                color = Color(0xFFD6E6F5),
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
