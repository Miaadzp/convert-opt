package ir.miaad.optionheatmap

import android.content.Intent
import android.provider.Settings
import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticIssue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ir.miaad.optionheatmap.core.notifications.AlertNotificationManager
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettings
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettingsRepository
import ir.miaad.optionheatmap.core.service.DataSyncService
import ir.miaad.optionheatmap.monitoroption.AlertHistoryScreen
import ir.miaad.optionheatmap.core.monitor.DataFreshness
import ir.miaad.optionheatmap.core.monitor.MonitorDataStore
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.monitor.MonitorSymbolSnapshot
import ir.miaad.optionheatmap.core.monitor.QueueSide
import ir.miaad.optionheatmap.monitoroption.MonitorColors
import ir.miaad.optionheatmap.monitoroption.MonitorRow
import ir.miaad.optionheatmap.monitoroption.QueueChartPoint
import ir.miaad.optionheatmap.monitoroption.MonitorScreen
import ir.miaad.optionheatmap.flowsmart.FlowOrderScreen
import ir.miaad.optionheatmap.flowsmart.OrderFlowViewMode
import ir.miaad.optionheatmap.flowsmart.SmartMoneyViewMode
import ir.miaad.optionheatmap.flowsmart.SmartMoneyTableScreen
import ir.miaad.optionheatmap.monitoroption.QueueState
import ir.miaad.optionheatmap.ui.components.CompactTsetmcStatusBar
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val DIAG_TAG = "OH-DIAG-UI"
private val TAB_TITLES = listOf("رصد صف", "آپشن", "جریان سفارش", "پول هوشمند")

@Composable
fun AppShell(onExportDiagnostic: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var orderFlowViewMode by remember { mutableStateOf(OrderFlowViewMode.SHORT) }
    var smartMoneyViewMode by remember { mutableStateOf(SmartMoneyViewMode.SHORT) }
    var settingsOpen by remember { mutableStateOf(false) }
    var calendarOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var watchlistOpen by remember { mutableStateOf(false) }
    var doctorOpen by remember { mutableStateOf(false) }
    var doctorIssues by remember { mutableStateOf(emptyList<DiagnosticIssue>()) }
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
    var currentJalaliDateKey by remember { mutableStateOf(WorkCalendarRepository.currentJalaliDate().key()) }
    val todayHistory = remember(history, currentJalaliDateKey) {
        history.filter { WorkCalendarRepository.jalaliDateAt(it.alert.timeMs).key() == currentJalaliDateKey }
    }

    LaunchedEffect(appResumed) {
        while (appResumed) {
            MonitorDataStore.resetQueueChartDayIfNeeded()
            currentJalaliDateKey = WorkCalendarRepository.currentJalaliDate().key()
            delay(30_000L)
        }
    }

    LaunchedEffect(appResumed) {
        DiagnosticLog.i(DIAG_TAG, "APP_LIFECYCLE resumed=$appResumed")
    }

    LaunchedEffect(settings.visibleAlertCount) {
        DiagnosticLog.i(DIAG_TAG, "SETTINGS_VISIBLE_ALERT_LIMIT value=${settings.visibleAlertCount}")
        AlertCenter.setVisibleLimit(settings.visibleAlertCount)
    }

    LaunchedEffect(watchlist) {
        DiagnosticLog.i(DIAG_TAG, "WATCHLIST_STATE total=${watchlist.size} enabled=${watchlist.count { it.enabled }}")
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
                    CompactTsetmcStatusBar(
                        snapshots = snapshots,
                        settings = settings,
                        watchlist = watchlist,
                        onOpenDoctor = { issues -> doctorIssues = issues; doctorOpen = true },
                        onIssuesChanged = { doctorIssues = it }
                    )
                    Box(Modifier.weight(1f)) {
                        when {
                            doctorOpen -> DoctorScreen(currentIssues = doctorIssues, onBack = { doctorOpen = false })
                            calendarOpen -> CalendarScreen(onBack = { calendarOpen = false })
                            settingsOpen -> SettingsScreen(
                                settings = settings,
                                notificationStatus = notificationStatus,
                                onOpenCalendar = {
                                    DiagnosticLog.i(DIAG_TAG, "UI_OPEN section=work_calendar")
                                    calendarOpen = true
                                },
                                onExportDiagnostic = {
                                    DiagnosticLog.i(DIAG_TAG, "DIAGNOSTIC_EXPORT_REQUESTED source=settings_button")
                                    onExportDiagnostic()
                                },
                                onOpenNotificationSettings = {
                                    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        putExtra(Settings.EXTRA_CHANNEL_ID, AlertNotificationManager.CHANNEL_ID)
                                    }
                                    context.startActivity(intent)
                                },
                                onSave = { updated ->
                                    scope.launch {
                                        try {
                                            val monitoringChanged = settings.monitoringRequested != updated.monitoringRequested
                                            SettingsRepository.save(updated)
                                            DiagnosticLog.i(DIAG_TAG, "SETTINGS_SAVE_OK monitoringRequested=${updated.monitoringRequested} monitoringChanged=$monitoringChanged")
                                            if (monitoringChanged) {
                                                if (updated.monitoringRequested) DataSyncService.requestStart(context)
                                                else DataSyncService.requestStop(context)
                                            }
                                            settingsOpen = false
                                        } catch (error: Exception) {
                                            DiagnosticLog.e(DIAG_TAG, "SETTINGS_SAVE_FAILED", error)
                                        }
                                    }
                                },
                                onClose = { settingsOpen = false }
                            )
                            historyOpen -> AlertHistoryScreen(entries = todayHistory, onBack = { historyOpen = false })
                            watchlistOpen -> WatchlistScreen(items = watchlist, onClose = { watchlistOpen = false })
                            tab == 0 -> MonitorScreen(
                                rows = rows,
                                alerts = alerts,
                                alertFontSp = settings.alertFontSp,
                                animationDurationMs = settings.alertAnimationDurationMs,
                                timerActive = appResumed && !settingsOpen && !historyOpen && !doctorOpen,
                                onClearAllAlerts = { AlertCenter.clearAll() },
                                onSettingsClick = {
                                    DiagnosticLog.i(DIAG_TAG, "UI_OPEN section=settings")
                                    settingsOpen = true
                                },
                                onHistoryClick = {
                                    DiagnosticLog.i(DIAG_TAG, "UI_OPEN section=alert_history")
                                    historyOpen = true
                                },
                                onSymbolLongPress = { row -> if (row.insCode.isNotBlank()) selectedSymbol = row },
                                feedbackMasterEnabled = settings.feedbackMasterEnabled,
                                onFeedbackMasterChange = { enabled -> scope.launch { SettingsRepository.save(settings.copy(feedbackMasterEnabled = enabled)) } },
                                onWatchlistClick = {
                                    DiagnosticLog.i(DIAG_TAG, "UI_OPEN section=watchlist")
                                    watchlistOpen = true
                                }
                            )
                            tab == 2 -> FlowOrderScreen(
                                watchlist = watchlist,
                                viewMode = orderFlowViewMode,
                                onViewModeChange = { orderFlowViewMode = it }
                            )
                            tab == 3 -> SmartMoneyTableScreen(
                                watchlist = watchlist,
                                viewMode = smartMoneyViewMode,
                                onViewModeChange = { smartMoneyViewMode = it }
                            )
                            else -> {
                                DiagnosticLog.w(DIAG_TAG, "UI_SECTION_UNAVAILABLE tabIndex=$tab title=${TAB_TITLES.getOrNull(tab) ?: "unknown"}")
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("این تب هنوز ساخته نشده", color = MonitorColors.TextDim)
                                }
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
                    if (!calendarOpen && !doctorOpen) TabBar(selected = tab, onSelect = {
                        DiagnosticLog.i(DIAG_TAG, "UI_TAB_SELECTED index=$it title=${TAB_TITLES.getOrNull(it) ?: "unknown"}")
                        tab = it
                    })
                }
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
        queueHistory = queueHistory.map { (timestampMs, queueVolume) ->
            QueueChartPoint(timestampMs, queueVolume)
        },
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
