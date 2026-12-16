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
import ir.miaad.optionheatmap.core.archive.ArchiveDatabase
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainWorker
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxQueues
import ir.miaad.optionheatmap.core.archive.ArchiveStorage
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticEventStore
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.monitor.MonitorDataStore
import ir.miaad.optionheatmap.core.monitor.QueueChartSamplingPolicy
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryStatus
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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

internal const val CALENDAR_REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1_000L

internal fun calendarRefreshDelayMs(checkDurationMs: Long): Long =
    (CALENDAR_REFRESH_INTERVAL_MS - checkDurationMs).coerceAtLeast(0L)

class DataSyncService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val cleanupScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var pollingJob: Job? = null
    private var queueChartJob: Job? = null
    private var calendarRefreshJob: Job? = null
    private var monitoringWatcherJob: Job? = null
    private var cleanupJob: Job? = null
    // All three fields below are owned by lifecycleLock. The pending slot coalesces
    // repeated Stops without allowing a request to disappear behind an active owner.
    private var cleanupOwnerActive = false
    private var cleanupFinalizing = false
    private var pendingStopRequest: StopRequest? = null
    @Volatile private var androidTimeoutReached = false
    private var notificationCommandRevision = -1L
    private val timeoutFinalizerScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val archiveOutboxQueues by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ArchiveOutboxQueues(ArchiveStorage(ArchiveDatabase.getInstance(this)))
    }
    private val archiveOutboxDrainWorker by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ArchiveOutboxDrainWorker(archiveOutboxQueues)
    }
    private var archiveOutboxDrainJob: Job? = null
    // Defer Scheduler construction until startPolling(), after Android has attached the service Context.
    private val shortEngineScheduler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ShortEngineScheduler(archiveOutboxQueues = archiveOutboxQueues)
    }

    private data class StopRequest(
        val reason: String,
        val startId: Int?,
        val expectedRevision: Long?
    )

    companion object {
        const val CHANNEL_ID = "data_sync_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "ir.miaad.optionheatmap.STOP_SERVICE"
        private const val ACTION_REFRESH = "ir.miaad.optionheatmap.REFRESH_SERVICE_NOTIFICATION"
        private const val ACTION_INITIAL_REFRESH = "ir.miaad.optionheatmap.INITIAL_MARKET_REFRESH"
        private const val EXTRA_FORCE_DISABLE = "force_disable_monitoring"
        private const val EXTRA_COMMAND_REVISION = "monitoring_command_revision"
        private const val POLL_INTERVAL_MS = 10_000L
        private val lifecycleLock = Any()
        private var startRequestPending = false
        private var serviceInstanceActive = false
        private var serviceStopping = false
        private var restartRequestedAfterStop = false
        // In-process ordering fence for Start requests racing validated notification Stops.
        private var lifecycleCommandGeneration = 0L

        fun requestStart(context: Context) {
            val appContext = context.applicationContext
            var shouldStart = false
            var shouldRefresh = false
            synchronized(lifecycleLock) {
                lifecycleCommandGeneration += 1L
                when {
                    serviceInstanceActive && serviceStopping -> restartRequestedAfterStop = true
                    serviceInstanceActive -> shouldRefresh = true
                    !startRequestPending -> {
                        startRequestPending = true
                        shouldStart = true
                    }
                }
            }
            if (shouldRefresh) {
                appContext.startService(Intent(appContext, DataSyncService::class.java).setAction(ACTION_REFRESH))
            }
            if (shouldStart) {
                try {
                    ContextCompat.startForegroundService(
                        appContext,
                        Intent(appContext, DataSyncService::class.java)
                    )
                } catch (error: Exception) {
                    synchronized(lifecycleLock) { startRequestPending = false }
                    throw error
                }
            }
        }

        fun isServiceActive(): Boolean = synchronized(lifecycleLock) {
            serviceInstanceActive && !serviceStopping
        }

        fun requestInitialRefresh(context: Context) {
            val appContext = context.applicationContext
            val active = synchronized(lifecycleLock) { serviceInstanceActive && !serviceStopping }
            if (active) {
                appContext.startService(Intent(appContext, DataSyncService::class.java).setAction(ACTION_INITIAL_REFRESH))
            } else {
                requestStart(appContext)
            }
        }

        fun requestStop(context: Context) {
            val active = synchronized(lifecycleLock) { serviceInstanceActive }
            if (active) return // The service's settings watcher owns this stop.
            SettingsRepository.initialize(context.applicationContext)
            CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
                runCatching { SettingsRepository.clearRecoveryIfMonitoringDisabled() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not clear recovery state after inactive stop", it) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        DiagnosticLog.initialize(this)
        DiagnosticEventStore.initialize(this)
        DiagnosticLog.i("OH-DataSync", "SERVICE_CREATED")
        synchronized(lifecycleLock) {
            serviceInstanceActive = true
            serviceStopping = false
            startRequestPending = false
        }
        SettingsRepository.initialize(this)
        WatchlistRepository.initialize(this)
        WorkCalendarRepository.initialize(this)
        startCalendarRefresh()
        MonitorDataStore.initialize(this)
        AlertCenter.initialize(this)
        createNotificationChannel()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DiagnosticLog.i("OH-DataSync", "SERVICE_START_COMMAND action=${intent?.action ?: "default"} startId=$startId flags=$flags")
        synchronized(lifecycleLock) {
            startRequestPending = false
            if (serviceStopping && intent?.action != ACTION_STOP) {
                restartRequestedAfterStop = true
                return START_NOT_STICKY
            }
        }

        if (intent?.action == ACTION_INITIAL_REFRESH) {
            serviceScope.launch {
                val settings = SettingsRepository.settings.first()
                if (settings.monitoringRequested && settings.monitoringEnabled) {
                    try {
                        MonitorDataStore.refreshAll(forceInitial = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        DiagnosticLog.e("OH-DataSync", "INITIAL_REFRESH_FAILED", error)
                    }
                } else {
                    DiagnosticLog.i("OH-DataSync", "INITIAL_REFRESH_SKIPPED reason=monitoring_disabled")
                }
            }
            return START_STICKY
        }

        if (intent?.action == ACTION_STOP) {
            val expectedRevision = intent.getLongExtra(EXTRA_COMMAND_REVISION, -1L)
            val forceDisable = intent.getBooleanExtra(EXTRA_FORCE_DISABLE, false)
            val generationAtStopArrival = synchronized(lifecycleLock) { lifecycleCommandGeneration }
            if (forceDisable && expectedRevision >= 0L) {
                serviceScope.launch {
                    val acceptedRevision = SettingsRepository.requestMonitoringStop(expectedRevision)
                    if (acceptedRevision != null) {
                        // The DataStore transaction accepted this Stop against the
                        // notification revision. Any newer Start after command arrival
                        // increments lifecycleCommandGeneration and wins the lock race.
                        scheduleStopMonitoring("USER_STOP", startId, acceptedRevision, generationAtStopArrival)
                    }
                }
            }
            return START_NOT_STICKY
        }

        val initialNotification = buildNotification("در حال بررسی ارتباط با TSETMC...", includeStopAction = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, initialNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }
        // Capture the lifecycle generation before starting the asynchronous settings
        // read. If a newer Start arrives while this snapshot is being read, its
        // generation invalidates any Stop derived from the stale snapshot.
        val generationBeforeSettingsRead = synchronized(lifecycleLock) {
            lifecycleCommandGeneration
        }
        serviceScope.launch {
            val settings = SettingsRepository.settings.first()
            notificationCommandRevision = SettingsRepository.readMonitoringCommandRevision()
            if (!settings.monitoringRequested) {
                scheduleStopMonitoring(
                    "USER_DISABLED",
                    startId,
                    notificationCommandRevision,
                    expectedLifecycleGeneration = generationBeforeSettingsRead
                )
                return@launch
            }
            updateNotification("در حال بررسی ارتباط با TSETMC...")
            ConnectionRecoveryController.start(this@DataSyncService, serviceScope) { status ->
                updateNotification(status.notificationText())
            }
            SettingsRepository.markMonitoringServiceStarted()
            try {
                MonitorDataStore.refreshAll(forceInitial = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DiagnosticLog.e("OH-DataSync", "INITIAL_REFRESH_FAILED", error)
            }
            startPolling()
        }
        return START_STICKY
    }

    private fun startCalendarRefresh() {
        if (calendarRefreshJob?.isActive == true) return
        calendarRefreshJob = serviceScope.launch {
            while (isActive) {
                val checkStartedAt = SystemClock.elapsedRealtime()
                try {
                    WorkCalendarRepository.updateFromInternet()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DiagnosticLog.e("OH-DataSync", "CALENDAR_REFRESH_FAILED", error)
                }
                val checkDuration = SystemClock.elapsedRealtime() - checkStartedAt
                delay(calendarRefreshDelayMs(checkDuration))
            }
        }
    }

    private fun startPolling() {
        DiagnosticLog.i("OH-DataSync", "SERVICE_POLLING_STARTED")
        startCalendarRefresh()
        shortEngineScheduler.start(serviceScope)
        if (archiveOutboxDrainJob?.isActive != true) {
            archiveOutboxDrainJob = archiveOutboxDrainWorker.start(serviceScope)
        }
        if (monitoringWatcherJob?.isActive != true) {
            monitoringWatcherJob = serviceScope.launch {
                SettingsRepository.settings.map { it.monitoringRequested }.distinctUntilChanged().collect { enabled ->
                    if (!enabled) stopForMonitoringDisabled()
                }
            }
        }
        if (queueChartJob?.isActive != true) {
            queueChartJob = serviceScope.launch {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    val waitMs = QueueChartSamplingPolicy.MINUTE_MS - (now % QueueChartSamplingPolicy.MINUTE_MS)
                    delay(waitMs)
                    try {
                        MonitorDataStore.recordQueueMinute()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        DiagnosticLog.e("OH-DataSync", "QUEUE_CHART_SAMPLE_FAILED", error)
                    }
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
                    // Outside the session, refreshAll polls only symbols traded in the last five minutes.
                    // Holidays allow the app-entry initial fetch only; periodic API requests are skipped.
                    MonitorDataStore.refreshAll()
                    counter++
                    val marketOpen = WorkCalendarRepository.isMarketWindowOpen()
                    if (ConnectionRecoveryController.status.value.phase == ConnectionRecoveryPhase.CONNECTED) {
                        updateNotification(
                            if (marketOpen) "رصد فعال • دور $counter"
                            else "سرویس فعال • خارج از ساعات معاملات • دور $counter"
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DiagnosticLog.e("OH-DataSync", "POLL_CYCLE_FAILED counter=$counter", error)
                    if (ConnectionRecoveryController.status.value.phase == ConnectionRecoveryPhase.CONNECTED) {
                        runCatching { updateNotification("خطای موقت دریافت داده؛ تلاش مجدد...") }
                            .onFailure { DiagnosticLog.e("OH-DataSync", "POLL_ERROR_NOTIFICATION_FAILED", it) }
                    }
                }
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                delay((POLL_INTERVAL_MS - elapsed).coerceAtLeast(0L))
            }
        }
    }

    private suspend fun stopForMonitoringDisabled() {
        // The settings flow has already observed monitoringRequested=false. Capture
        // the command generation before reading the durable revision so a concurrent
        // newer Start either invalidates this handoff or runs after it and re-queues.
        val generation = synchronized(lifecycleLock) { lifecycleCommandGeneration }
        // The Flow emission can be stale by the time its collector runs. Recheck
        // current intent before treating it as the latest Stop command.
        val latestSettings = SettingsRepository.settings.first()
        if (latestSettings.monitoringRequested) return
        val revision = try {
            SettingsRepository.readMonitoringCommandRevision()
        } catch (error: Exception) {
            DiagnosticLog.e("OH-DataSync", "Could not read Stop revision from settings watcher", error)
            null
        }
        scheduleStopMonitoring("USER_DISABLED", startId = null, expectedRevision = revision,
            expectedLifecycleGeneration = generation)
    }

    private fun scheduleStopMonitoring(
        reason: String,
        startId: Int?,
        expectedRevision: Long?,
        expectedLifecycleGeneration: Long? = null
    ) {
        // Notification Stops are revalidated in onStartCommand immediately before
        // this synchronous lifecycle-lock handoff. The generation fence protects the
        // interval between that read and acquiring lifecycleLock.
        enqueueStopMonitoring(reason, startId, expectedRevision, expectedLifecycleGeneration)
    }

    private fun enqueueStopMonitoring(
        reason: String,
        startId: Int?,
        expectedRevision: Long?,
        expectedLifecycleGeneration: Long?
    ) {
        var ownerToStart: Job? = null
        synchronized(lifecycleLock) {
            if (!serviceInstanceActive || androidTimeoutReached) return
            if (expectedLifecycleGeneration != null &&
                lifecycleCommandGeneration != expectedLifecycleGeneration
            ) {
                // A Start arrived after this Stop was accepted; never let the older
                // notification command consume its restart request.
                return
            }
            if (expectedRevision != null) {
                // This notification Stop is still the latest persisted command.
                // It supersedes any older Start queued for onDestroy, including while
                // cleanupFinalizing is true.
                restartRequestedAfterStop = false
            }
            serviceStopping = true
            pendingStopRequest = StopRequest(reason, startId, expectedRevision)

            if (!cleanupOwnerActive && !cleanupFinalizing) {
                cleanupOwnerActive = true
                ownerToStart = cleanupScope.launch(start = CoroutineStart.LAZY) {
                    drainPendingStopRequests()
                }
                cleanupJob = ownerToStart
            }
        }
        ownerToStart?.start()
    }

    /**
     * The sole cleanup owner drains Stop requests until it can atomically release
     * ownership. A Stop arriving before that release fills pendingStopRequest; a Stop
     * arriving after release creates the next owner. There is no discarded-owner gap.
     */
    private suspend fun drainPendingStopRequests() {
        try {
            while (!androidTimeoutReached) {
                val request = synchronized(lifecycleLock) {
                    pendingStopRequest.also { pendingStopRequest = null }
                }

                if (request == null) {
                    var resumeForNewStart = false
                    var released = false
                    synchronized(lifecycleLock) {
                        when {
                            pendingStopRequest != null -> Unit
                            restartRequestedAfterStop -> {
                                restartRequestedAfterStop = false
                                resumeForNewStart = true
                            }
                            else -> {
                                cleanupOwnerActive = false
                                cleanupJob = null
                                serviceStopping = false
                                released = true
                            }
                        }
                    }
                    if (resumeForNewStart) {
                        resumeAfterSupersededStop()
                        continue
                    }
                    if (released) return
                    continue
                }

                val shouldFinalize = try {
                    performStopAttempt(request)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DiagnosticLog.e("OH-DataSync", "Monitoring cleanup attempt failed; checking pending Stop handoff", error)
                    // Match the existing fail-closed stop behavior if cleanup itself
                    // fails. Pending requests and a concurrent newer Start are checked
                    // again before the final destructive step.
                    true
                }

                if (!shouldFinalize || androidTimeoutReached) {
                    if (!androidTimeoutReached) resumeAfterSupersededStop()
                    continue
                }

                // Re-read the latest persisted intent/revision immediately before
                // finalization. The conditional DataStore edit is the linearization
                // point against a concurrent Start/Stop command.
                var latest = SettingsRepository.settings.first()
                if (latest.monitoringRequested) {
                    resumeAfterSupersededStop()
                    continue
                }
                var latestRevision = SettingsRepository.readMonitoringCommandRevision()
                var committed = SettingsRepository.finishMonitoringUserStop(
                    request.reason,
                    latestRevision
                )
                if (!committed) {
                    latest = SettingsRepository.settings.first()
                    if (latest.monitoringRequested) {
                        resumeAfterSupersededStop()
                        continue
                    }
                    latestRevision = SettingsRepository.readMonitoringCommandRevision()
                    committed = SettingsRepository.finishMonitoringUserStop(
                        request.reason,
                        latestRevision
                    )
                    if (!committed &&
                        SettingsRepository.readServiceStopReason() == "ANDROID_DATA_SYNC_TIMEOUT"
                    ) {
                        // A prior Android timeout already committed the stopped state.
                        committed = true
                    }
                    if (!committed) {
                        // A command changed while committing. Re-enter the loop and
                        // re-read the authoritative intent rather than stopping stale.
                        continue
                    }
                }

                var mustDrainPending = false
                var mustResume = false
                var mayFinalize = false
                synchronized(lifecycleLock) {
                    when {
                        pendingStopRequest != null -> mustDrainPending = true
                        restartRequestedAfterStop -> {
                            restartRequestedAfterStop = false
                            mustResume = true
                        }
                        else -> {
                            cleanupFinalizing = true
                            mayFinalize = true
                            // Keep this decision and stopSelf in one critical section.
                            // A Stop arriving before this boundary is drained above;
                            // a Start arriving after it is queued for onDestroy restart.
                            cleanupOwnerActive = false
                            cleanupJob = null
                            finalizeUserStop()
                        }
                    }
                }

                when {
                    mustDrainPending -> continue
                    mustResume -> {
                        resumeAfterSupersededStop()
                        continue
                    }
                    mayFinalize -> return
                }
            }
        } catch (cancelled: CancellationException) {
            // Preserve cancellation semantics, but never strand lifecycle ownership.
            // Android timeout has its own independent finalizer and must remain sole owner.
            if (!androidTimeoutReached) {
                failSafeFinalizeCleanup("Cleanup coroutine cancelled", cancelled)
            }
            throw cancelled
        } catch (error: Throwable) {
            if (!androidTimeoutReached) {
                failSafeFinalizeCleanup("Unexpected cleanup failure; forcing service teardown", error)
            }
            // Ordinary DataStore/cleanup failures are fail-closed: leave the persisted
            // user intent untouched, release foreground resources, and let a queued
            // newer Start be consumed by onDestroy.
            if (error !is Exception) throw error
        } finally {
            synchronized(lifecycleLock) {
                if (androidTimeoutReached) {
                    cleanupOwnerActive = false
                    cleanupJob = null
                    pendingStopRequest = null
                } else if (cleanupFinalizing) {
                    cleanupOwnerActive = false
                    cleanupJob = null
                    pendingStopRequest = null
                }
            }
        }
    }

    private fun failSafeFinalizeCleanup(message: String, cause: Throwable) {
        DiagnosticLog.e("OH-DataSync", message, cause)
        synchronized(lifecycleLock) {
            if (androidTimeoutReached) return
            // DataStore may be unreadable: do not guess the latest revision and do not
            // overwrite monitoringRequested. Stop the incomplete service safely.
            // restartRequestedAfterStop is deliberately preserved for a newer Start.
            pendingStopRequest = null
            cleanupFinalizing = true
            cleanupOwnerActive = false
            cleanupJob = null
            finalizeUserStop()
        }
    }

    /**
     * Stops active work, then reports whether the latest persisted user intent still
     * authorizes stopping. It never performs stopSelf or relinquishes owner ownership.
     */
    private suspend fun performStopAttempt(request: StopRequest): Boolean {
        DiagnosticLog.i("OH-DataSync", "SERVICE_STOP_ATTEMPT reason=${request.reason} startId=${request.startId} expectedRevision=${request.expectedRevision}")
        pollingJob?.cancel()
        pollingJob = null
        queueChartJob?.cancel()
        queueChartJob = null
        calendarRefreshJob?.cancel()
        calendarRefreshJob = null
        monitoringWatcherJob?.cancel()
        monitoringWatcherJob = null
        shortEngineScheduler.stop()
        archiveOutboxDrainJob?.cancel()
        archiveOutboxDrainJob = null
        // The SettingsRepository transaction below owns retry-state clearing and
        // checks the latest user command. Controller shutdown itself does not erase it.
        ConnectionRecoveryController.stop(clearPersistedState = false)

        if (androidTimeoutReached) return false

        while (!androidTimeoutReached) {
            val settings = SettingsRepository.settings.first()
            if (settings.monitoringRequested) return false

            val revision = SettingsRepository.readMonitoringCommandRevision()
            if (SettingsRepository.finishMonitoringUserStop(request.reason, revision)) {
                return true
            }
            if (SettingsRepository.readServiceStopReason() == "ANDROID_DATA_SYNC_TIMEOUT") {
                // Timeout already committed the stopped state; do not spin forever
                // trying to replace its authoritative stop reason.
                return true
            }
            // Revision changed during the conditional edit. Loop and inspect the new
            // intent; a newer Start causes a resume, while a newer Stop is honored.
        }
        return false
    }

    private suspend fun resumeAfterSupersededStop() {
        if (androidTimeoutReached) return
        notificationCommandRevision = SettingsRepository.readMonitoringCommandRevision()
        runCatching { SettingsRepository.markMonitoringServiceStarted() }
            .onFailure { DiagnosticLog.e("OH-DataSync", "Could not persist resumed service state", it) }
        ConnectionRecoveryController.start(this, serviceScope) { status ->
            updateNotification(status.notificationText())
        }
        startPolling()
        // Do not change cleanupOwnerActive/serviceStopping here. The owner performs
        // the atomic pending-request check and ownership handoff after this returns.
    }

    private fun finalizeUserStop() {
        try {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                .onFailure { DiagnosticLog.e("OH-DataSync", "Could not stop foreground notification during cleanup", it) }
            runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
                .onFailure { DiagnosticLog.e("OH-DataSync", "Could not remove notification during cleanup", it) }
            runCatching { releaseWakeLock() }
                .onFailure { DiagnosticLog.e("OH-DataSync", "Could not release WakeLock during cleanup", it) }
        } finally {
            // A newer Start after the finalization decision is queued by requestStart
            // under lifecycleLock and restarted from onDestroy.
            stopSelf()
        }
    }

    private fun buildNotification(content: String, includeStopAction: Boolean = notificationCommandRevision >= 0L): Notification {
        val stopIntent = Intent(this, DataSyncService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_FORCE_DISABLE, true)
            putExtra(EXTRA_COMMAND_REVISION, notificationCommandRevision)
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
            .apply { if (includeStopAction) addAction(0, "توقف", stopPendingIntent) }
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
        DiagnosticLog.e("OH-DataSync", "ANDROID_DATA_SYNC_TIMEOUT startId=$startId fgsType=$fgsType")
        androidTimeoutReached = true
        synchronized(lifecycleLock) {
            serviceStopping = true
            pendingStopRequest = null
        }

        // Timeout is an independent finalizer, even if a user-stop cleanup already
        // owns teardown. All cleanup is inside this independent scope so an earlier
        // stop path, cancellation, or ordinary exception cannot skip the finally block.
        timeoutFinalizerScope.launch {
            try {
                runCatching { pollingJob?.cancel() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not cancel polling on timeout", it) }
                pollingJob = null
                runCatching { queueChartJob?.cancel() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not stop queue chart sampler on timeout", it) }
                queueChartJob = null
                runCatching { calendarRefreshJob?.cancel() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not cancel calendar refresh on timeout", it) }
                calendarRefreshJob = null
                runCatching { monitoringWatcherJob?.cancel() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not cancel monitoring watcher on timeout", it) }
                monitoringWatcherJob = null
                runCatching { cleanupJob?.cancel() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not cancel user cleanup on timeout", it) }
                cleanupJob = null
                runCatching { shortEngineScheduler.stop() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not stop scheduler on timeout", it) }
                runCatching { archiveOutboxDrainJob?.cancel() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not stop archive drain on timeout", it) }
                archiveOutboxDrainJob = null
                runCatching { ConnectionRecoveryController.stopImmediately() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not stop recovery controller on timeout", it) }

                try {
                    val persisted = withTimeoutOrNull(1_500L) {
                        SettingsRepository.markMonitoringServiceStopped("ANDROID_DATA_SYNC_TIMEOUT")
                        true
                    } ?: false
                    if (!persisted) {
                        DiagnosticLog.e("OH-DataSync", "Timed out persisting Android dataSync timeout state")
                    }
                } catch (error: Throwable) {
                    // IOException and all other persistence failures are non-fatal to
                    // Android's mandatory foreground-service shutdown deadline.
                    DiagnosticLog.e("OH-DataSync", "Could not persist Android dataSync timeout state", error)
                }
            } finally {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not stop foreground notification on timeout", it) }
                runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not remove notification on timeout", it) }
                runCatching { releaseWakeLock() }
                    .onFailure { DiagnosticLog.e("OH-DataSync", "Could not release WakeLock on timeout", it) }
                // Do not use stopSelf(startId): a newer startId must not defeat timeout.
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        DiagnosticLog.i("OH-DataSync", "SERVICE_DESTROYED")
        // Close the start window before cancelling scopes. A concurrent Start either
        // observes this state and queues a restart, or observes the inactive state below.
        synchronized(lifecycleLock) { serviceStopping = true }
        pollingJob?.cancel()
        queueChartJob?.cancel()
        queueChartJob = null
        calendarRefreshJob?.cancel()
        calendarRefreshJob = null
        monitoringWatcherJob?.cancel()
        shortEngineScheduler.stop()
        archiveOutboxDrainJob?.cancel()
        archiveOutboxDrainJob = null
        ConnectionRecoveryController.stopImmediately()
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        serviceScope.cancel()
        cleanupScope.cancel()
        releaseWakeLock()
        val restartAfterStop = synchronized(lifecycleLock) {
            serviceInstanceActive = false
            serviceStopping = false
            cleanupOwnerActive = false
            cleanupFinalizing = false
            cleanupJob = null
            pendingStopRequest = null
            startRequestPending = restartRequestedAfterStop && !androidTimeoutReached
            (restartRequestedAfterStop && !androidTimeoutReached).also { restartRequestedAfterStop = false }
        }
        super.onDestroy()
        if (restartAfterStop) {
            try {
                ContextCompat.startForegroundService(
                    applicationContext,
                    Intent(applicationContext, DataSyncService::class.java)
                )
            } catch (error: Exception) {
                synchronized(lifecycleLock) { startRequestPending = false }
                DiagnosticLog.e("OH-DataSync", "Could not restart service after stop race", error)
            }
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
