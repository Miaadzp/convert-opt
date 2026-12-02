package ir.miaad.optionheatmap.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.monitor.MonitorDataStore
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryStatus
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

class DataSyncService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var pollingJob: Job? = null
    private var monitoringWatcherJob: Job? = null
    private val stopLock = Any()
    @Volatile private var monitoringStopStarted = false
    @Volatile private var androidTimeoutReached = false
    private val shortEngineScheduler = ShortEngineScheduler()

    companion object {
        const val CHANNEL_ID = "data_sync_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "ir.miaad.optionheatmap.STOP_SERVICE"
        private const val EXTRA_FORCE_DISABLE = "force_disable_monitoring"
        private const val POLL_INTERVAL_MS = 10_000L
        private val startRequestPending = AtomicBoolean(false)
        @Volatile private var serviceInstanceActive = false
        @Volatile private var serviceStopping = false
        @Volatile private var restartRequestedAfterStop = false

        fun requestStart(context: Context) {
            if (serviceInstanceActive) {
                if (serviceStopping) restartRequestedAfterStop = true
                return
            }
            if (!startRequestPending.compareAndSet(false, true)) return
            try {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, DataSyncService::class.java)
                )
            } catch (error: Exception) {
                startRequestPending.set(false)
                throw error
            }
        }

        fun isServiceActive(): Boolean = serviceInstanceActive && !serviceStopping

        fun requestStop(context: Context) {
            restartRequestedAfterStop = false
            if (!serviceInstanceActive) {
                // Even if Android already destroyed the service, an explicit user stop
                // must clear persisted retry state and mark the actual service inactive.
                SettingsRepository.initialize(context.applicationContext)
                CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
                    runCatching { SettingsRepository.clearRecoveryIfMonitoringDisabled() }
                        .onFailure { DiagnosticLog.e("OH-DataSync", "Could not clear recovery state after inactive stop", it) }
                }
                return
            }
            val intent = Intent(context.applicationContext, DataSyncService::class.java).apply {
                action = ACTION_STOP
            }
            context.applicationContext.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceInstanceActive = true
        serviceStopping = false
        restartRequestedAfterStop = false
        startRequestPending.set(false)
        SettingsRepository.initialize(this)
        WatchlistRepository.initialize(this)
        WorkCalendarRepository.initialize(this)
        MonitorDataStore.initialize(this)
        AlertCenter.initialize(this)
        createNotificationChannel()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startRequestPending.set(false)
        if (intent?.action == ACTION_STOP) {
            val forceDisable = intent.getBooleanExtra(EXTRA_FORCE_DISABLE, false)
            serviceScope.launch {
                if (forceDisable) {
                    restartRequestedAfterStop = false
                    SettingsRepository.setMonitoringRequested(false)
                }
                // A queued UI stop must not override a newer user request to resume monitoring.
                if (SettingsRepository.settings.first().monitoringRequested) {
                    if (serviceStopping) restartRequestedAfterStop = true
                    return@launch
                }
                stopMonitoring("USER_STOP", startId, clearRetryState = true)
            }
            return START_NOT_STICKY
        }

        val notification = buildNotification("در حال بررسی ارتباط با TSETMC...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        serviceScope.launch {
            if (!SettingsRepository.settings.first().monitoringRequested) {
                stopMonitoring("USER_DISABLED", startId, clearRetryState = true)
                return@launch
            }
            ConnectionRecoveryController.start(this@DataSyncService, serviceScope) { status ->
                updateNotification(status.notificationText())
            }
            SettingsRepository.markMonitoringServiceStarted()
            startPolling()
        }
        return START_STICKY
    }

    private fun startPolling() {
        shortEngineScheduler.start(serviceScope)
        if (monitoringWatcherJob?.isActive != true) {
            monitoringWatcherJob = serviceScope.launch {
                SettingsRepository.settings.map { it.monitoringRequested }.distinctUntilChanged().collect { enabled ->
                    if (!enabled) stopForMonitoringDisabled()
                }
            }
        }
        if (pollingJob?.isActive == true) return
        pollingJob = serviceScope.launch {
            var counter = 0
            while (isActive) {
                val startedAt = SystemClock.elapsedRealtime()
                try {
                    val settings = SettingsRepository.settings.first()
                    MonitorDataStore.updateAlertConfig(settings.toAlertConfig())
                    AlertCenter.setVisibleLimit(settings.visibleAlertCount)
                    if (!settings.monitoringRequested) {
                        stopForMonitoringDisabled()
                        return@launch
                    }
                    // Keep endpoint snapshots current outside the exchange session too.
                    // MonitorDataStore suppresses queue analysis and alerts while the market is closed.
                    MonitorDataStore.refreshAll()
                    counter++
                    val marketOpen = WorkCalendarRepository.isMarketWindowOpen()
                    if (ConnectionRecoveryController.status.value.phase == ConnectionRecoveryPhase.CONNECTED) {
                        updateNotification(
                            if (marketOpen) "رصد فعال • دور $counter"
                            else "سرویس فعال • خارج از ساعات معاملات • دور $counter"
                        )
                    }
                } catch (error: Exception) {
                    if (ConnectionRecoveryController.status.value.phase == ConnectionRecoveryPhase.CONNECTED) {
                        updateNotification("خطای موقت دریافت داده؛ تلاش مجدد...")
                    }
                }
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                delay((POLL_INTERVAL_MS - elapsed).coerceAtLeast(0L))
            }
        }
    }

    private suspend fun stopForMonitoringDisabled() {
        stopMonitoring("USER_DISABLED", startId = null, clearRetryState = true)
    }

    private suspend fun stopMonitoring(reason: String, startId: Int?, clearRetryState: Boolean) {
        val shouldStop = synchronized(stopLock) {
            if (monitoringStopStarted) false else {
                monitoringStopStarted = true
                serviceStopping = true
                true
            }
        }
        if (shouldStop && clearRetryState && SettingsRepository.settings.first().monitoringRequested) {
            // A newer enable request may arrive between the UI setting write and stop delivery.
            // Android's dataSync timeout is authoritative: never resume in-place after it fires.
            val canResumeInPlace = synchronized(stopLock) {
                if (androidTimeoutReached) false else {
                    monitoringStopStarted = false
                    serviceStopping = false
                    restartRequestedAfterStop = false
                    true
                }
            }
            if (canResumeInPlace) {
                runCatching {
                    SettingsRepository.markMonitoringServiceStarted()
                }.onFailure { DiagnosticLog.e("OH-DataSync", "Could not persist resumed service state", it) }
                ConnectionRecoveryController.start(this, serviceScope) { status ->
                    updateNotification(status.notificationText())
                }
                startPolling()
                return
            }
        }

        if (!shouldStop) {
            // Another stop path already owns teardown. Do not clear retry state if
            // a newer user request has re-enabled monitoring in the meantime.
            if (clearRetryState && !SettingsRepository.settings.first().monitoringRequested) {
                ConnectionRecoveryController.stop(clearPersistedState = true)
                runCatching {
                    SettingsRepository.markMonitoringServiceStopped(reason)
                }.onFailure { DiagnosticLog.e("OH-DataSync", "Could not persist duplicate stop state", it) }
            }
            return
        }

        val preserveRetryState = androidTimeoutReached &&
            SettingsRepository.settings.first().monitoringRequested
        val shouldClearRetryState = clearRetryState && !preserveRetryState

        pollingJob?.cancel()
        pollingJob = null
        monitoringWatcherJob = null
        shortEngineScheduler.stop()
        if (shouldClearRetryState) ConnectionRecoveryController.stop(clearPersistedState = true)
        else ConnectionRecoveryController.stopImmediately()
        runCatching {
            SettingsRepository.markMonitoringServiceStopped(reason)
        }.onFailure { DiagnosticLog.e("OH-DataSync", "Could not persist service stop state", it) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        if (startId != null) stopSelfResult(startId) else stopSelf()
    }

    private fun buildNotification(content: String): Notification {
        val stopIntent = Intent(this, DataSyncService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_FORCE_DISABLE, true)
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = packageManager.getLaunchIntentForPackage(packageName)
        val openPendingIntent = PendingIntent.getActivity(
            this, 1, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("زنجیره آپشن Heatmap")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "توقف", stopPendingIntent)
            .build()
    }

    private fun updateNotification(content: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(content))
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "رصد بازار", NotificationManager.IMPORTANCE_LOW).apply {
            description = "اعلان دائمی سرویس رصد"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OptionHeatmap::DataSyncWakeLock")
            .apply { acquire(6 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    // Android 15+ invokes this after the dataSync foreground-service time quota.
    override fun onTimeout(startId: Int, fgsType: Int) {
        val shouldHandle = synchronized(stopLock) {
            androidTimeoutReached = true
            if (monitoringStopStarted) false else {
                monitoringStopStarted = true
                serviceStopping = true
                true
            }
        }
        // A user-stop path already owns teardown and will call stopSelf after its
        // DataStore writes. Do not cancel that path by stopping the service here.
        if (!shouldHandle) return

        pollingJob?.cancel()
        pollingJob = null
        monitoringWatcherJob?.cancel()
        monitoringWatcherJob = null
        shortEngineScheduler.stop()
        // Stop network recovery without clearing its persisted retry state.
        ConnectionRecoveryController.stopImmediately()
        updateNotification("محدودیت زمانی Android؛ سرویس در حال توقف...")

        // Persist before stopSelf/onDestroy. If the Activity requests a restart while
        // this write is pending, onDestroy will restart only after this state is committed.
        serviceScope.launch {
            val persisted = withTimeoutOrNull(2_000L) {
                SettingsRepository.markMonitoringServiceStopped("ANDROID_DATA_SYNC_TIMEOUT")
                true
            } ?: false
            if (!persisted) {
                DiagnosticLog.e("OH-DataSync", "Timed out persisting Android dataSync timeout state")
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            releaseWakeLock()
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        pollingJob?.cancel()
        monitoringWatcherJob?.cancel()
        shortEngineScheduler.stop()
        ConnectionRecoveryController.stopImmediately()
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        serviceScope.cancel()
        releaseWakeLock()
        serviceInstanceActive = false
        serviceStopping = false
        startRequestPending.set(false)
        val restartAfterStop = restartRequestedAfterStop
        restartRequestedAfterStop = false
        super.onDestroy()
        if (restartAfterStop) {
            runCatching { requestStart(this) }
                .onFailure { DiagnosticLog.e("OH-DataSync", "Could not restart service after stop race", it) }
        }
    }

    private fun ConnectionRecoveryStatus.notificationText(): String = when (phase) {
        ConnectionRecoveryPhase.STOPPED -> "سرویس رصد متوقف است"
        ConnectionRecoveryPhase.STARTING -> "در حال بررسی ارتباط با TSETMC..."
        ConnectionRecoveryPhase.DEVICE_OFFLINE -> "ارتباط اینترنت دستگاه قطع است"
        ConnectionRecoveryPhase.VERIFYING -> "در حال بررسی دسترسی به TSETMC..."
        ConnectionRecoveryPhase.RETRYING -> "TSETMC در دسترس نیست؛ تلاش مجدد شماره $retryAttempt"
        ConnectionRecoveryPhase.CONNECTED -> "اتصال به TSETMC برقرار است"
        ConnectionRecoveryPhase.RECOVERED -> "اتصال به TSETMC بازیابی شد"
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
