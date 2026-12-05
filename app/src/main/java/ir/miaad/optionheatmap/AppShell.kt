package ir.miaad.optionheatmap

import android.content.Intent
import android.provider.Settings
import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.miaad.optionheatmap.core.notifications.AlertNotificationManager
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettings
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettingsRepository
import ir.miaad.optionheatmap.core.service.DataSyncService
import ir.miaad.optionheatmap.monitoroption.AlertHistoryScreen
import ir.miaad.optionheatmap.core.monitor.DataFreshness
import ir.miaad.optionheatmap.core.monitor.MonitorDataStore
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.monitor.MonitorSymbolSnapshot
import ir.miaad.optionheatmap.core.monitor.QueueSide
import ir.miaad.optionheatmap.monitoroption.MonitorColors
import ir.miaad.optionheatmap.monitoroption.MonitorRow
import ir.miaad.optionheatmap.monitoroption.MonitorScreen
import ir.miaad.optionheatmap.flowsmart.FlowOrderScreen
import ir.miaad.optionheatmap.flowsmart.OrderFlowViewMode
import ir.miaad.optionheatmap.flowsmart.SmartMoneyHelpScreen
import ir.miaad.optionheatmap.monitoroption.QueueState
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.time.Instant
import java.time.ZoneId

private const val DIAG_TAG = "OH-DIAG-UI"
private val TAB_TITLES = listOf("رصد صف", "آپشن", "جریان سفارش", "پول هوشمند")

@Composable
fun AppShell(onExportDiagnostic: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var orderFlowViewMode by remember { mutableStateOf(OrderFlowViewMode.SHORT) }
    var settingsOpen by remember { mutableStateOf(false) }
    var calendarOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var watchlistOpen by remember { mutableStateOf(false) }
    var selectedSymbol by remember { mutableStateOf<MonitorRow?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var appResumed by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appResumed = true
                Lifecycle.Event.ON_STOP -> appResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val settings by SettingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val perSymbolSettings by SymbolAlertSettingsRepository.settings.collectAsStateWithLifecycle()
    val alerts by AlertCenter.visibleAlerts.collectAsStateWithLifecycle()
    val history by AlertCenter.history.collectAsStateWithLifecycle()
    val snapshots by MonitorDataStore.snapshots.collectAsStateWithLifecycle()
    val watchlist by WatchlistRepository.items.collectAsStateWithLifecycle()
    val notificationStatus = remember(context, appResumed) { AlertNotificationManager.status(context) }
    val rows = remember(snapshots) { snapshots.map { it.toMonitorRow() } }

    LaunchedEffect(settings.visibleAlertCount) {
        AlertCenter.setVisibleLimit(settings.visibleAlertCount)
    }

    LaunchedEffect(watchlist) {
        MonitorDataStore.syncWatchlist()
    }

    LaunchedEffect(snapshots) {
        DiagnosticLog.i(DIAG_TAG, "SNAPSHOT_RECEIVED count=${snapshots.size} " + snapshots.joinToString {
            "${it.symbol}(priceNull=${it.price == null},priceValue=${it.price?.lastTrade},bestNull=${it.best == null},limitsNull=${it.limits == null},priceStatus=${it.priceHealth.status},bestStatus=${it.bestHealth.status},infoStatus=${it.infoHealth.status})"
        })
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = darkColorScheme(background = MonitorColors.Dark, surface = MonitorColors.Dark)) {
            Surface(Modifier.fillMaxSize(), color = MonitorColors.Dark, contentColor = MonitorColors.TextMain) {
                Column(Modifier.fillMaxSize().systemBarsPadding()) {
                    Button(onClick = onExportDiagnostic, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("ذخیره گزارش تشخیصی")
                    }
                    CompactTsetmcStatusBar(snapshots = snapshots)
                    Box(Modifier.weight(1f)) {
                        when {
                            calendarOpen -> CalendarScreen(onBack = { calendarOpen = false })
                            settingsOpen -> SettingsScreen(
                                settings = settings,
                                notificationStatus = notificationStatus,
                                onOpenCalendar = { calendarOpen = true },
                                onOpenNotificationSettings = {
                                    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        putExtra(Settings.EXTRA_CHANNEL_ID, AlertNotificationManager.CHANNEL_ID)
                                    }
                                    context.startActivity(intent)
                                },
                                onSave = { updated ->
                                    scope.launch {
                                        val monitoringChanged = settings.monitoringRequested != updated.monitoringRequested
                                        SettingsRepository.save(updated)
                                        if (monitoringChanged) {
                                            if (updated.monitoringRequested) DataSyncService.requestStart(context)
                                            else DataSyncService.requestStop(context)
                                        }
                                        settingsOpen = false
                                    }
                                },
                                onClose = { settingsOpen = false }
                            )
                            historyOpen -> AlertHistoryScreen(entries = history, onBack = { historyOpen = false })
                            watchlistOpen -> WatchlistScreen(items = watchlist, onClose = { watchlistOpen = false })
                            tab == 0 -> MonitorScreen(
                                rows = rows,
                                alerts = alerts,
                                alertFontSp = settings.alertFontSp,
                                animationDurationMs = settings.alertAnimationDurationMs,
                                timerActive = appResumed && !settingsOpen && !historyOpen,
                                onClearAllAlerts = { AlertCenter.clearAll() },
                                onSettingsClick = { settingsOpen = true },
                                onHistoryClick = { historyOpen = true },
                                onSymbolLongPress = { row -> if (row.insCode.isNotBlank()) selectedSymbol = row },
                                feedbackMasterEnabled = settings.feedbackMasterEnabled,
                                onFeedbackMasterChange = { enabled -> scope.launch { SettingsRepository.save(settings.copy(feedbackMasterEnabled = enabled)) } },
                                onWatchlistClick = { watchlistOpen = true }
                            )
                            tab == 2 -> FlowOrderScreen(
                                watchlist = watchlist,
                                viewMode = orderFlowViewMode,
                                onViewModeChange = { orderFlowViewMode = it }
                            )
                            tab == 3 -> SmartMoneyHelpScreen(
                                viewMode = orderFlowViewMode,
                                onViewModeChange = { orderFlowViewMode = it }
                            )
                            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("این تب هنوز ساخته نشده", color = MonitorColors.TextDim)
                            }
                        }
                    }
                    selectedSymbol?.let { selected ->
                        val symbolSettings = perSymbolSettings[selected.insCode] ?: SymbolAlertSettings()
                        AlertDialog(
                            onDismissRequest = { selectedSymbol = null },
                            title = { Text("تنظیم هشدار ${selected.symbol}") },
                            text = {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("هشدار داخل برنامه", modifier = Modifier.weight(1f), fontSize = 14.sp)
                                        Switch(checked = symbolSettings.inAppEnabled, onCheckedChange = { enabled ->
                                            SymbolAlertSettingsRepository.save(selected.insCode, symbolSettings.copy(inAppEnabled = enabled))
                                        })
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("اعلان سیستمی اندروید", modifier = Modifier.weight(1f), fontSize = 14.sp)
                                        Switch(checked = symbolSettings.systemNotificationEnabled, onCheckedChange = { enabled ->
                                            SymbolAlertSettingsRepository.save(selected.insCode, symbolSettings.copy(systemNotificationEnabled = enabled))
                                        })
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { selectedSymbol = null }) { Text("بستن") } }
                        )
                    }
                    if (!calendarOpen) TabBar(selected = tab, onSelect = { tab = it })
                }
            }
        }
    }
}

@Composable
private fun CompactStatusLabel(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 2
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = 10.sp,
        textAlign = TextAlign.Center,
        maxLines = maxLines,
        softWrap = true,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun CompactTsetmcStatusBar(snapshots: List<MonitorSymbolSnapshot>) {
    val connection by ConnectionRecoveryController.status.collectAsStateWithLifecycle()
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
        ConnectionRecoveryPhase.RETRYING -> "اتصال مجدد"
        ConnectionRecoveryPhase.STARTING, ConnectionRecoveryPhase.VERIFYING -> "در حال بررسی"
        ConnectionRecoveryPhase.STOPPED -> "غیرفعال"
    }
    val connectionColor = when (connection.phase) {
        ConnectionRecoveryPhase.CONNECTED, ConnectionRecoveryPhase.RECOVERED -> MonitorColors.Accent
        ConnectionRecoveryPhase.DEVICE_OFFLINE, ConnectionRecoveryPhase.RETRYING -> androidx.compose.ui.graphics.Color(0xFFFFB74D)
        else -> MonitorColors.TextDim
    }
    val lastSuccessfulEndpointMs = snapshots
        .flatMap { snapshot ->
            listOfNotNull(
                snapshot.infoHealth.lastSuccessMs,
                snapshot.priceHealth.lastSuccessMs,
                snapshot.bestHealth.lastSuccessMs
            )
        }
        .maxOrNull()
    val timeLabel = lastSuccessfulEndpointMs?.let { timestamp ->
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tehran")
        }.format(Date(timestamp))
    } ?: "--:--:--"

    val marketColor = if (marketLabel == "بازار باز") {
        MonitorColors.Accent
    } else {
        androidx.compose.ui.graphics.Color(0xFFFFD166)
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth()
            .background(MonitorColors.Light)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        if (maxWidth < 380.dp) {
            // Narrow phones: give the last-success time a full-width second row.
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompactStatusLabel(
                        text = "● $connectionLabel",
                        color = connectionColor,
                        modifier = Modifier.weight(1f)
                    )
                    CompactStatusLabel(
                        text = "● $marketLabel",
                        color = marketColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                CompactStatusLabel(
                    text = "↻ $timeLabel",
                    color = MonitorColors.TextDim,
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 1
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompactStatusLabel(
                    text = "● $connectionLabel",
                    color = connectionColor,
                    modifier = Modifier.weight(1f)
                )
                CompactStatusLabel(
                    text = "● $marketLabel",
                    color = marketColor,
                    modifier = Modifier.weight(1.15f)
                )
                CompactStatusLabel(
                    text = "↻ $timeLabel",
                    color = MonitorColors.TextDim,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
            }
        }
    }
}

private fun MonitorSymbolSnapshot.toMonitorRow(): MonitorRow {
    val side = result?.side ?: QueueSide.NONE
    val health = "قیمت ${priceHealth.status.label()} • صف ${bestHealth.status.label()} • حدود ${infoHealth.status.label()}"
    val time = lastCompleteCycleMs?.let {
        val formatter = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tehran")
        }
        "تحلیل ${formatter.format(Date(it))}"
    }.orEmpty()
    val change = price?.let {
        if (it.yesterday > 0.0) (it.lastTrade - it.yesterday) / it.yesterday * 100.0 else 0.0
    } ?: 0.0
    return MonitorRow(
        symbol = symbol,
        insCode = insCode.orEmpty(),
        changePct = change,
        price = price?.lastTrade?.toLong() ?: 0L,
        queueState = when (side) {
            QueueSide.BUY -> QueueState.BUY
            QueueSide.SELL -> QueueState.SELL
            QueueSide.NONE -> QueueState.NONE
        },
        queueVolume = result?.queueVolume ?: 0.0,
        queueChangePct = result?.queueChangePct,
        volumeRatio = result?.volumeMultiple,
        tradable = tradable,
        spark = spark,
        healthText = health,
        lastUpdateText = time
    )
}

private fun DataFreshness.label(): String = when (this) {
    DataFreshness.WAITING -> "انتظار"
    DataFreshness.FRESH -> "تازه"
    DataFreshness.STALE -> "قدیمی"
    DataFreshness.ERROR -> "خطا"
}

@Composable
private fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(MonitorColors.Light)) {
        TAB_TITLES.forEachIndexed { index, title ->
            Box(Modifier.weight(1f).clickable { onSelect(index) }.padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                Text(
                    title, fontSize = 12.sp,
                    fontWeight = if (index == selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (index == selected) MonitorColors.Accent else MonitorColors.TextDim
                )
            }
        }
    }
}
