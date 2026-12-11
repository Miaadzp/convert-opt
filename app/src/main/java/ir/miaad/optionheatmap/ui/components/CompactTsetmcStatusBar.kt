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
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.*
import ir.miaad.optionheatmap.core.network.ApiTrafficStats
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.service.DataSyncService
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.monitoroption.MonitorColors
import kotlinx.coroutines.delay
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
fun CompactTsetmcStatusBar(
    snapshots: List<MonitorSymbolSnapshot>,
    settings: AppSettings,
    watchlist: List<WatchlistItem>
) {
    val connection by ConnectionRecoveryController.status.collectAsStateWithLifecycle()
    val calendarState by WorkCalendarRepository.state.collectAsStateWithLifecycle()
    val traffic by ApiTrafficStats.stats.collectAsStateWithLifecycle()
    val flowShort by ShortEngineRegistry.flow.results.collectAsStateWithLifecycle()
    val smartShort by ShortEngineRegistry.smartMoney.results.collectAsStateWithLifecycle()
    val flowMid by ShortEngineRegistry.flowMid.results.collectAsStateWithLifecycle()
    val smartMid by ShortEngineRegistry.smartMoneyMid.results.collectAsStateWithLifecycle()
    var clockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var detailsOpen by remember { mutableStateOf(false) }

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
    val endpointFailed = activeSnapshots.any {
        it.infoHealth.status == DataFreshness.ERROR ||
            it.priceHealth.status == DataFreshness.ERROR ||
            it.bestHealth.status == DataFreshness.ERROR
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
    val flowMidLate = overdue(flowMid, settings.flowMidRefreshSeconds)
    val smartMidLate = overdue(smartMid, settings.smartMidRefreshSeconds)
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
    val lastTrade = activeSnapshots.mapNotNull { it.price?.lastTradeAtMs }.maxOrNull()
    val lastCompleteAnalysis = activeSnapshots.mapNotNull { it.lastCompleteCycleMs }.maxOrNull()
    val engineTimes = listOf(
        "جریان سفارش کوتاه" to flowShort.values.maxOfOrNull { it.timestampMs },
        "پول هوشمند کوتاه" to smartShort.values.maxOfOrNull { it.timestampMs },
        "جریان سفارش میانی" to flowMid.values.maxOfOrNull { it.timestampMs },
        "پول هوشمند میانی" to smartMid.values.maxOfOrNull { it.timestampMs }
    )

    Row(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .background(Color(0xFF102A43), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text("● $connectionLabel", color = when (connection.phase) {
                ConnectionRecoveryPhase.CONNECTED, ConnectionRecoveryPhase.RECOVERED -> MonitorColors.Up
                ConnectionRecoveryPhase.DEVICE_OFFLINE -> MonitorColors.Down
                ConnectionRecoveryPhase.STOPPED -> Color.Gray
                else -> Color(0xFFFFB74D)
            }, fontSize = 9.sp)
            Text("● $marketLabel", color = if (marketOpen) MonitorColors.Accent else Color(0xFFFFD166), fontSize = 9.sp)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(clockMs)), color = Color(0xFF8CC8FF), fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { detailsOpen = true }) {
                Box(Modifier.size(8.dp).background(healthColor, CircleShape))
                Spacer(Modifier.width(5.dp))
                Text("status", color = Color.White, fontSize = 9.sp)
            }
        }
        Text(
            "(${String.format(Locale.US, "%.1f", traffic.receivedBodyBytes / 1024.0)}KB / ${traffic.requestCount})",
            modifier = Modifier.weight(1f),
            color = Color(0xFFD6E6F5),
            fontSize = 8.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Start
        )
    }

    if (detailsOpen) {
        AlertDialog(
            onDismissRequest = { detailsOpen = false },
            title = { Text("وضعیت نرم‌افزار") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("وضعیت: " + when (level) {
                        HealthLevel.GOOD -> "سالم"
                        HealthLevel.DELAYED -> "با تأخیر"
                        HealthLevel.BROKEN -> "اختلال"
                        HealthLevel.STOPPED -> "رصد خاموش"
                    })
                    Text("اتصال: $connectionLabel")
                    Text("بازار: $marketLabel")
                    Text("سرویس دریافت: " + if (serviceActive) "فعال" else "غیرفعال")
                    Text("تقویم: " + if (calendarDelayed) "نیازمند به‌روزرسانی" else "به‌روز")
                    Text("آخرین بررسی موفق تقویم: ${timeText(calendarState.lastUpdatedMs.takeIf { it > 0L })}")
                    val healthReasons = buildList {
                        if (settings.monitoringRequested && !serviceActive) add("قرمز: سرویس دریافت داده فعال نیست")
                        if (connection.phase == ConnectionRecoveryPhase.DEVICE_OFFLINE) add("قرمز: اینترنت دستگاه قطع است")
                        if (connection.phase == ConnectionRecoveryPhase.RETRYING) add("قرمز: ارتباط با TSETMC برقرار نیست و تلاش مجدد در جریان است")
                        if (connection.phase == ConnectionRecoveryPhase.STARTING) add("زرد: اتصال به TSETMC هنوز در حال بررسی است")
                        if (connection.phase == ConnectionRecoveryPhase.VERIFYING) add("زرد: دسترسی به TSETMC در حال تأیید است")
                        activeSnapshots.forEach { snapshot ->
                            listOf(
                                "اطلاعات نماد" to snapshot.infoHealth,
                                "قیمت" to snapshot.priceHealth,
                                "دفتر سفارش" to snapshot.bestHealth
                            ).forEach { (label, health) ->
                                if (health.status == DataFreshness.ERROR) {
                                    add("قرمز: دریافت $label برای ${snapshot.symbol} ناموفق بود؛ ${health.message ?: "خطای نامشخص"}")
                                } else if (marketOpen && (health.lastSuccessMs?.let { clockMs - it > ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER } ?: true)) {
                                    add("زرد: دریافت $label برای ${snapshot.symbol} بیش از موعد به‌روزرسانی عقب افتاده است")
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
                            }.map { code -> watchlist.firstOrNull { it.insCode == code }?.symbol ?: code }
                        if (marketOpen) {
                            staleCodes(flowShort, settings.flowRefreshSeconds).forEach { add("زرد: موتور جریان سفارش کوتاه برای $it دیرکرد دارد") }
                            staleCodes(smartShort, settings.smartRefreshSeconds).forEach { add("زرد: موتور پول هوشمند کوتاه برای $it دیرکرد دارد") }
                            staleCodes(flowMid, settings.flowMidRefreshSeconds).forEach { add("زرد: موتور جریان سفارش میانی برای $it دیرکرد دارد") }
                            staleCodes(smartMid, settings.smartMidRefreshSeconds).forEach { add("زرد: موتور پول هوشمند میانی برای $it دیرکرد دارد") }
                        }
                        if (calendarDelayed) add("زرد: تقویم معاملاتی به‌روز نشده یا آخرین بررسی موفق آن بیش از ۲۴ ساعت قبل بوده است")
                        if (isEmpty() && level == HealthLevel.DELAYED) add("زرد: وضعیت اتصال یا یکی از اجزای رصد هنوز به حالت پایدار نرسیده است")
                        if (isEmpty() && level == HealthLevel.BROKEN) add("قرمز: یکی از اجزای اصلی برنامه دچار اختلال شده است")
                    }
                    if (healthReasons.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("دلایل تغییر رنگ نشانگر:")
                        healthReasons.forEach { Text("• $it") }
                    }
                    Text("آخرین معامله: ${timeText(lastTrade)}")
                    Text("آخرین دریافت موفق اطلاعات نماد: ${timeText(activeSnapshots.mapNotNull { it.infoHealth.lastSuccessMs }.maxOrNull())}")
                    Text("آخرین دریافت موفق قیمت: ${timeText(activeSnapshots.mapNotNull { it.priceHealth.lastSuccessMs }.maxOrNull())}")
                    Text("آخرین دریافت موفق دفتر سفارش: ${timeText(activeSnapshots.mapNotNull { it.bestHealth.lastSuccessMs }.maxOrNull())}")
                    Text("آخرین دریافت موفق جست‌وجو: ${timeText(activeSnapshots.mapNotNull { it.searchHealth.lastSuccessMs }.maxOrNull())}")
                    Text("آخرین تحلیل رصد صف: ${timeText(lastCompleteAnalysis)}")
                    engineTimes.forEach { (name, timestamp) -> Text("آخرین خروجی $name: ${timeText(timestamp)}") }
                    Text("تلاش بعدی اتصال: ${timeText(connection.nextAttemptAtMs.takeIf { it > 0L })}")
                }
            },
            confirmButton = { TextButton(onClick = { detailsOpen = false }) { Text("بستن") } }
        )
    }
}

/*
 * توسعه‌دهندگان و عامل‌های هوش مصنوعی آینده:
 * با افزودن هر قابلیت جدید، وضعیت سلامت آن و زمان‌های مهم مرتبط با آن را
 * نیز به پنجره status اضافه کنید؛ تعریف موعد به‌روزرسانی باید از زمان‌بندی همان قابلیت پیروی کند.
 */
