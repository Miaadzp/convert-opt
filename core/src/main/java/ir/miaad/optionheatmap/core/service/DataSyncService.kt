package ir.miaad.optionheatmap.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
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

class DataSyncService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var pollingJob: Job? = null
    private var monitoringWatcherJob: Job? = null
    private val stopLock = Any()
    @Volatile private var monitoringStopStarted = false
    private val shortEngineScheduler = ShortEngineScheduler()

    companion object {
        const val CHANNEL_ID = "data_sync_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "ir.miaad.optionheatmap.STOP_SERVICE"
        private const val POLL_INTERVAL_MS = 10_000L
    }

    override fun onCreate() {
        super.onCreate()
        SettingsRepository.initialize(this)
        WatchlistRepository.initialize(this)
        WorkCalendarRepository.initialize(this)
        MonitorDataStore.initialize(this)
        AlertCenter.initialize(this)
        createNotificationChannel()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                pollingJob?.cancel()
                shortEngineScheduler.stop()
                ConnectionRecoveryController.stop(clearPersistedState = true)
                stopForeground(STOP_FOREGROUND_REMOVE)
                getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                stopSelfResult(startId)
            }
            return START_NOT_STICKY
        }

        val notification = buildNotification("در حال بررسی ارتباط با TSETMC...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        ConnectionRecoveryController.start(this, serviceScope) { status ->
            updateNotification(status.notificationText())
        }
        startPolling()
        return START_STICKY
    }

    private fun startPolling() {
        shortEngineScheduler.start(serviceScope)
        if (monitoringWatcherJob?.isActive != true) {
            monitoringWatcherJob = serviceScope.launch {
                SettingsRepository.settings.map { it.monitoringEnabled }.distinctUntilChanged().collect { enabled ->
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
                    if (!settings.monitoringEnabled) {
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
        val shouldStop = synchronized(stopLock) {
            if (monitoringStopStarted) false else {
                monitoringStopStarted = true
                true
            }
        }
        if (!shouldStop) return
        shortEngineScheduler.stop()
        ConnectionRecoveryController.stop(clearPersistedState = true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun buildNotification(content: String): Notification {
        val stopIntent = Intent(this, DataSyncService::class.java).apply { action = ACTION_STOP }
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
        pollingJob?.cancel()
        shortEngineScheduler.stop()
        ConnectionRecoveryController.stopImmediately()
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        serviceScope.cancel()
        releaseWakeLock()
        stopSelf(startId)
    }

    override fun onDestroy() {
        pollingJob?.cancel()
        shortEngineScheduler.stop()
        ConnectionRecoveryController.stopImmediately()
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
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
