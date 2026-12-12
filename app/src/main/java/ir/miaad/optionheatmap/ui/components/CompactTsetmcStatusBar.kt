package ir.miaad.optionheatmap.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticEventStore
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticIssue
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticSeverity
import androidx.compose.ui.platform.LocalContext
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.*
import ir.miaad.optionheatmap.core.network.ApiTrafficStats
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.service.DataSyncService
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.monitoroption.MonitorColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.time.Instant
import java.time.ZoneId

private enum class HealthLevel { GOOD, DELAYED, BROKEN, STOPPED }

private const val ENDPOINT_REFRESH_INTERVAL_MS = 10_000L
private const val HEALTH_GRACE_MULTIPLIER = 2L
private const val CALENDAR_REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1_000L

private fun timeText(value: Long?): String = value?.takeIf { it > 0L }?.let {
    SimpleDateFormat("yyyy/MM/dd  HH:mm:ss", Locale.US).format(Date(it))
} ?: "ثبت نشده"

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
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = androidx.compose.ui.text.style.TextOverflow.Visible
    )
}

@Composable
fun CompactTsetmcStatusBar(
    snapshots: List<MonitorSymbolSnapshot>,
    settings: AppSettings,
    watchlist: List<WatchlistItem>,
    onOpenDoctor: (List<DiagnosticIssue>) -> Unit,
    onIssuesChanged: (List<DiagnosticIssue>) -> Unit
) {
    val connection by ConnectionRecoveryController.status.collectAsStateWithLifecycle()
    val calendarState by WorkCalendarRepository.state.collectAsStateWithLifecycle()
    val traffic by ApiTrafficStats.stats.collectAsStateWithLifecycle()
    val flowShort by ShortEngineRegistry.flow.results.collectAsStateWithLifecycle()
    val smartShort by ShortEngineRegistry.smartMoney.results.collectAsStateWithLifecycle()
    val flowMid by ShortEngineRegistry.flowMid.results.collectAsStateWithLifecycle()
    val smartMid by ShortEngineRegistry.smartMoneyMid.results.collectAsStateWithLifecycle()
    var clockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            clockMs = System.currentTimeMillis()
        }
    }

    val tehranNow = Instant.ofEpochMilli(clockMs).atZone(ZoneId.of("Asia/Tehran"))
    val tradingDate = WorkCalendarRepository.jalaliDateAt(clockMs)
    val marketOpen = WorkCalendarRepository.isMarketWindowOpen(tehranNow)
    val marketLabel = when {
        marketOpen -> "بازار باز"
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

    val enabledCodes = remember(watchlist) { watchlist.filter { it.enabled }.map { it.insCode }.toSet() }
    val activeSnapshots = remember(snapshots, enabledCodes) { snapshots.filter { it.insCode != null && it.insCode in enabledCodes } }
    val endpointSuccesses = activeSnapshots.flatMap {
        listOf(it.infoHealth.lastSuccessMs, it.priceHealth.lastSuccessMs, it.bestHealth.lastSuccessMs)
    }.filterNotNull()
    val latestEndpointSuccess = endpointSuccesses.maxOrNull()
    val endpointFailed = marketOpen && activeSnapshots.any { snapshot ->
        listOf(snapshot.infoHealth, snapshot.priceHealth, snapshot.bestHealth).any {
            it.hasRecentError(clockMs, ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER)
        }
    }
    val endpointDelayed = marketOpen && enabledCodes.isNotEmpty() && activeSnapshots.any { snapshot ->
        listOf(snapshot.infoHealth, snapshot.priceHealth, snapshot.bestHealth).any { health ->
            health.lastSuccessMs?.let { clockMs - it > ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER } ?: true
        }
    }

    fun overdue(results: Map<String, out Any>, intervalSeconds: Int): Boolean {
        if (!marketOpen || enabledCodes.isEmpty()) return false
        return enabledCodes.any { code ->
            val timestamp = when (val result = results[code]) {
                is FlowEngineResult -> result.timestampMs
                is SmartMoneyEngineResult -> result.timestampMs
                is FlowMidResult -> result.timestampMs
                is SmartMoneyMidResult -> result.timestampMs
                else -> 0L
            }
            timestamp <= 0L || clockMs - timestamp > intervalSeconds * 1_000L * HEALTH_GRACE_MULTIPLIER
        }
    }

    val flowLate = overdue(flowShort, settings.flowRefreshSeconds)
    val smartLate = overdue(smartShort, settings.smartRefreshSeconds)
    val flowMidLate = overdue(flowMid, settings.flowRefreshSeconds)
    val smartMidLate = overdue(smartMid, settings.smartRefreshSeconds)
    val calendarDelayed = calendarState.lastUpdatedMs <= 0L ||
        clockMs - calendarState.lastUpdatedMs > CALENDAR_REFRESH_INTERVAL_MS
    val serviceActive = DataSyncService.isServiceActive()
    val level = when {
        !settings.monitoringRequested -> HealthLevel.STOPPED
        !serviceActive || connection.phase == ConnectionRecoveryPhase.DEVICE_OFFLINE ||
            connection.phase == ConnectionRecoveryPhase.RETRYING -> HealthLevel.BROKEN
        connection.phase == ConnectionRecoveryPhase.STARTING ||
            connection.phase == ConnectionRecoveryPhase.VERIFYING -> HealthLevel.DELAYED
        endpointFailed -> HealthLevel.BROKEN
        endpointDelayed || flowLate || smartLate || flowMidLate || smartMidLate || calendarDelayed -> HealthLevel.DELAYED
        connection.phase == ConnectionRecoveryPhase.CONNECTED ||
            connection.phase == ConnectionRecoveryPhase.RECOVERED -> HealthLevel.GOOD
        else -> HealthLevel.DELAYED
    }
    val healthColor = when (level) {
        HealthLevel.GOOD -> Color(0xFF35C878)
        HealthLevel.DELAYED -> Color(0xFFFFC247)
        HealthLevel.BROKEN -> Color(0xFFE34B4B)
        HealthLevel.STOPPED -> Color.Black
    }
    val lastTradeTimestampMs = activeSnapshots.mapNotNull { it.price?.lastTradeAtMs }.maxOrNull()
    val timeLabel = lastTradeTimestampMs?.let { timestamp ->
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tehran")
        }.format(Date(timestamp))
    } ?: "--:--:--"
    val lastCompleteAnalysis = activeSnapshots.mapNotNull { it.lastCompleteCycleMs }.maxOrNull()
    val engineTimes = listOf(
        "جریان سفارش کوتاه" to flowShort.values.maxOfOrNull { it.timestampMs },
        "پول هوشمند کوتاه" to smartShort.values.maxOfOrNull { it.timestampMs },
        "جریان سفارش میانی" to flowMid.values.maxOfOrNull { it.timestampMs },
        "پول هوشمند میانی" to smartMid.values.maxOfOrNull { it.timestampMs }
    )

    val doctorIssues = buildList {
        if (!settings.monitoringRequested) {
            add(DiagnosticIssue("monitoring.off", "رصد", DiagnosticSeverity.INFO, "رصد خاموش است", "درخواست رصد غیرفعال شده است."))
        } else {
            if (!serviceActive) add(DiagnosticIssue("service.inactive", "سرویس دریافت", DiagnosticSeverity.ERROR,
                "سرویس دریافت داده فعال نیست", "رصد درخواست شده، اما سرویس دریافت داده در حال اجرا نیست."))
            when (connection.phase) {
                ConnectionRecoveryPhase.DEVICE_OFFLINE -> add(DiagnosticIssue("connection.offline", "اتصال", DiagnosticSeverity.ERROR,
                    "اینترنت دستگاه قطع است", "اتصال شبکه معتبر در دستگاه شناسایی نشده است."))
                ConnectionRecoveryPhase.RETRYING -> add(DiagnosticIssue("connection.retrying", "اتصال به TSETMC", DiagnosticSeverity.ERROR,
                    "ارتباط با TSETMC برقرار نیست", "سامانه در حال تلاش مجدد است؛ تلاش بعدی: ${timeText(connection.nextAttemptAtMs.takeIf { it > 0L })}."))
                ConnectionRecoveryPhase.STARTING -> add(DiagnosticIssue("connection.starting", "اتصال به TSETMC", DiagnosticSeverity.WARNING,
                    "اتصال در حال راه‌اندازی است", "کنترل‌کننده اتصال هنوز بررسی اولیه را کامل نکرده است."))
                ConnectionRecoveryPhase.VERIFYING -> add(DiagnosticIssue("connection.verifying", "اتصال به TSETMC", DiagnosticSeverity.WARNING,
                    "دسترسی به TSETMC در حال تأیید است", "پاسخ سرور هنوز برای تأیید دسترسی کافی نیست."))
                ConnectionRecoveryPhase.STOPPED -> if (serviceActive) add(DiagnosticIssue("connection.controller_stopped", "کنترل‌کننده اتصال", DiagnosticSeverity.ERROR,
                    "کنترل‌کننده اتصال متوقف است", "سرویس رصد فعال است، اما کنترل‌کننده اتصال در وضعیت توقف قرار دارد."))
                else -> Unit
            }
            enabledCodes.forEach { code ->
                val symbol = watchlist.firstOrNull { it.insCode == code }?.symbol ?: code
                val snapshot = activeSnapshots.firstOrNull { it.insCode == code }
                if (snapshot == null && marketOpen) {
                    add(DiagnosticIssue("symbol.snapshot.$code", "دریافت نماد", DiagnosticSeverity.WARNING,
                        "داده‌ای برای $symbol دریافت نشده است", "نماد در فهرست رصد فعال است، اما هنوز تصویر داده‌ای برای آن ثبت نشده است."))
                } else if (snapshot != null) {
                    listOf("اطلاعات نماد" to ("info" to snapshot.infoHealth), "قیمت" to ("price" to snapshot.priceHealth),
                        "دفتر سفارش" to ("best" to snapshot.bestHealth)).forEach { (label, pair) ->
                        val health = pair.second
                        if (marketOpen && health.hasRecentError(clockMs, ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER)) {
                            add(DiagnosticIssue("data.$code.${pair.first}", "دریافت داده", DiagnosticSeverity.ERROR,
                                "دریافت $label برای $symbol ناموفق است", health.message ?: "منبع داده خطا گزارش کرده است."))
                        } else if (marketOpen && (health.lastSuccessMs?.let { clockMs - it > ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER } ?: true)) {
                            add(DiagnosticIssue("data.$code.${pair.first}", "دریافت داده", DiagnosticSeverity.WARNING,
                                "دریافت $label برای $symbol عقب افتاده است", "آخرین دریافت موفق: ${timeText(health.lastSuccessMs)}."))
                        }
                    }
                }
            }
            fun staleCodes(results: Map<String, out Any>, intervalSeconds: Int): List<String> =
                enabledCodes.filter { code ->
                    val timestamp = when (val result = results[code]) {
                        is FlowEngineResult -> result.timestampMs
                        is SmartMoneyEngineResult -> result.timestampMs
                        is FlowMidResult -> result.timestampMs
                        is SmartMoneyMidResult -> result.timestampMs
                        else -> 0L
                    }
                    timestamp <= 0L || clockMs - timestamp > intervalSeconds * 1_000L * HEALTH_GRACE_MULTIPLIER
                }
            if (marketOpen) {
                listOf(
                    Triple("engine.flow.short", "موتور جریان سفارش کوتاه", flowShort),
                    Triple("engine.smart.short", "موتور پول هوشمند کوتاه", smartShort),
                    Triple("engine.flow.mid", "موتور جریان سفارش میانی", flowMid),
                    Triple("engine.smart.mid", "موتور پول هوشمند میانی", smartMid)
                ).forEachIndexed { index, entry ->
                    val interval = if (index == 0 || index == 2) settings.flowRefreshSeconds else settings.smartRefreshSeconds
                    staleCodes(entry.third, interval).forEach { code ->
                        val symbol = watchlist.firstOrNull { it.insCode == code }?.symbol ?: code
                        add(DiagnosticIssue("${entry.first}.$code", "موتورهای تحلیل", DiagnosticSeverity.WARNING,
                            "${entry.second} برای $symbol خروجی به‌روز ندارد", "بازه تنظیم‌شده: $interval ثانیه."))
                    }
                }
            }
            if (calendarDelayed) add(DiagnosticIssue("calendar.stale", "تقویم معاملاتی", DiagnosticSeverity.WARNING,
                "تقویم معاملاتی به‌روز نیست", "آخرین بررسی موفق: ${timeText(calendarState.lastUpdatedMs.takeIf { it > 0L })}."))
        }
    }
    val latestDoctorIssues by rememberUpdatedState(doctorIssues)

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            withContext(Dispatchers.IO) {
                DiagnosticEventStore.updateActiveIssues(latestDoctorIssues)
            }
        }
    }

    LaunchedEffect(doctorIssues) {
        withContext(Dispatchers.IO) {
            DiagnosticEventStore.initialize(context)
            DiagnosticEventStore.updateActiveIssues(doctorIssues)
        }
        onIssuesChanged(doctorIssues)
    }

    val trafficLabel = "(${String.format(Locale.US, "%.1f", traffic.receivedBodyBytes / 1024.0)}KB / ${traffic.requestCount})"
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
                modifier = Modifier.clickable { onOpenDoctor(doctorIssues) }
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

/*
 * توسعه‌دهندگان و عامل‌های هوش مصنوعی آینده:
 * با افزودن هر قابلیت جدید، وضعیت سلامت آن و زمان‌های مهم مرتبط با آن را
 * نیز به پنجره status اضافه کنید؛ تعریف موعد به‌روزرسانی باید از زمان‌بندی همان قابلیت پیروی کند.
 */
}
