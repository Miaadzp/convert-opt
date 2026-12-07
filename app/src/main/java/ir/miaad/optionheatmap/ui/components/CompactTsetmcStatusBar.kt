package ir.miaad.optionheatmap.ui.components

import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.monitor.MonitorSymbolSnapshot
import ir.miaad.optionheatmap.core.network.ApiTrafficStats
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.monitoroption.MonitorColors
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.time.Instant
import java.time.ZoneId

@Composable
private fun CompactStatusLabel(
    text: String,
    color: androidx.compose.ui.graphics.Color,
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
fun CompactTsetmcStatusBar(snapshots: List<MonitorSymbolSnapshot>) {
    val connection by ConnectionRecoveryController.status.collectAsStateWithLifecycle()
    val traffic by ApiTrafficStats.stats.collectAsStateWithLifecycle()
    var clockMs by remember { mutableStateOf(System.currentTimeMillis()) }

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
        ConnectionRecoveryPhase.DEVICE_OFFLINE -> "اینترنت قطع"
        ConnectionRecoveryPhase.RETRYING -> "اتصال..."
        ConnectionRecoveryPhase.STARTING, ConnectionRecoveryPhase.VERIFYING -> "بررسی..."
        ConnectionRecoveryPhase.STOPPED -> "خاموش"
    }
    val connectionColor = when (connection.phase) {
        ConnectionRecoveryPhase.CONNECTED, ConnectionRecoveryPhase.RECOVERED -> MonitorColors.Up
        ConnectionRecoveryPhase.DEVICE_OFFLINE, ConnectionRecoveryPhase.STOPPED -> MonitorColors.Down
        ConnectionRecoveryPhase.STARTING, ConnectionRecoveryPhase.VERIFYING,
        ConnectionRecoveryPhase.RETRYING -> androidx.compose.ui.graphics.Color(0xFFFFB74D)
    }
    val lastTradeTimestampMs = snapshots
        .mapNotNull { it.price?.lastTradeAtMs }
        .maxOrNull()
    val timeLabel = lastTradeTimestampMs?.let { timestamp ->
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tehran")
        }.format(Date(timestamp))
    } ?: "--:--:--"
    val trafficLabel = "(${String.format(Locale.US, "%.1f", traffic.receivedBodyBytes / 1024.0)}KB / ${traffic.requestCount})"

    val marketColor = if (marketLabel == "بازار باز") {
        MonitorColors.Accent
    } else {
        androidx.compose.ui.graphics.Color(0xFFFFD166)
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .background(
                color = androidx.compose.ui.graphics.Color(0xFF102A43),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompactStatusLabel(
            text = "◉ $connectionLabel",
            color = connectionColor,
            modifier = Modifier.weight(1f)
        )
        CompactStatusLabel(
            text = "● $marketLabel",
            color = marketColor,
            modifier = Modifier.weight(1.15f)
        )
        Column(
            modifier = Modifier.weight(1.4f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CompactStatusLabel(
                text = "◷ $timeLabel",
                color = androidx.compose.ui.graphics.Color(0xFF8CC8FF),
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
            CompactStatusLabel(
                text = trafficLabel,
                color = androidx.compose.ui.graphics.Color(0xFFD6E6F5),
                fontSizeSp = 7,
                lineHeightSp = 7,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

