package ir.miaad.optionheatmap.core.service

import ir.miaad.optionheatmap.core.archive.ArchiveEngineType
import ir.miaad.optionheatmap.core.archive.EngineObservation
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxQueues
import ir.miaad.optionheatmap.core.archive.ArchiveSymbolSnapshot
import ir.miaad.optionheatmap.core.archive.ArchiveTimePolicy
import ir.miaad.optionheatmap.core.data.InstrumentRepository
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.monitor.ShortEngineDailyCoordinator
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.monitor.FlowEngine
import ir.miaad.optionheatmap.core.monitor.MidEngineCoordinator
import ir.miaad.optionheatmap.core.monitor.ShortEngineRegistry
import ir.miaad.optionheatmap.core.monitor.SmartMoneyEngine
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

/**
 * Runs independent short-engine loops.
 *
 * Refresh intervals are start-to-start targets. Each engine has a bounded worker pool,
 * and the shared request coordinator applies the global network concurrency limit.
 */
class ShortEngineScheduler(
    private val repository: InstrumentRepository = InstrumentRepository(),
    val flowEngine: FlowEngine = ShortEngineRegistry.flow,
    val smartMoneyEngine: SmartMoneyEngine = ShortEngineRegistry.smartMoney,
    private val settingsFlowProvider: () -> Flow<AppSettings> = { SettingsRepository.settings },
    private val watchlistProvider: () -> List<WatchlistItem> = { WatchlistRepository.items.value.filter { it.enabled } },
    private val flowCycleOverride: (suspend (WatchlistItem) -> Unit)? = null,
    private val smartCycleOverride: (suspend (WatchlistItem) -> Unit)? = null,
    private val intervalScale: Double = 1.0,
    private val workerCount: Int = DEFAULT_WORKER_COUNT,
    private val errorLogger: (String, Exception) -> Unit = { message, error ->
        DiagnosticLog.e("OH-ShortEngines", message, error)
    },
    private val midEngineCoordinator: MidEngineCoordinator = MidEngineCoordinator(errorLogger = errorLogger),
    private val isTradingDayProvider: () -> Boolean = { WorkCalendarRepository.isTradingDay() },
    private val archiveOutboxQueues: ArchiveOutboxQueues? = null
) {
    private val flowMidRefreshSeconds = MutableStateFlow(60)
    private val smartMoneyMidRefreshSeconds = MutableStateFlow(60)
    private var supervisor: Job? = null

    init {
        require(intervalScale > 0.0) { "intervalScale must be positive" }
        require(workerCount > 0) { "workerCount must be positive" }
    }

    fun start(scope: CoroutineScope) {
        if (supervisor?.isActive == true) return
        supervisor = scope.launch {
            val initial = settingsFlowProvider().first()
            flowMidRefreshSeconds.value = initial.flowMidRefreshSeconds
            smartMoneyMidRefreshSeconds.value = initial.smartMidRefreshSeconds
            coroutineScope {
                launch {
                    settingsFlowProvider().map { it.flowMidRefreshSeconds }.distinctUntilChanged()
                        .collect { flowMidRefreshSeconds.value = it }
                }
                launch {
                    settingsFlowProvider().map { it.smartMidRefreshSeconds }.distinctUntilChanged()
                        .collect { smartMoneyMidRefreshSeconds.value = it }
                }
                launch {
                    settingsFlowProvider().map { it.monitoringRequested to it.flowRefreshSeconds }.distinctUntilChanged()
                        .collectLatest { (enabled, refresh) -> if (enabled) runFlowLoop(refresh) }
                }
                launch {
                    settingsFlowProvider().map { it.monitoringRequested to it.smartRefreshSeconds }.distinctUntilChanged()
                        .collectLatest { (enabled, refresh) -> if (enabled) runSmartLoop(refresh) }
                }
            }
        }
    }

    fun stop() {
        supervisor?.cancel()
        supervisor = null
    }

    private suspend fun runFlowLoop(refreshSeconds: Int) {
        runEngineLoop(refreshSeconds, "FLOW") { item ->
            if (flowCycleOverride != null) flowCycleOverride.invoke(item) else processFlow(item)
        }
    }

    private suspend fun runSmartLoop(refreshSeconds: Int) {
        runEngineLoop(refreshSeconds, "SMART") { item ->
            if (smartCycleOverride != null) smartCycleOverride.invoke(item) else processSmart(item)
        }
    }

    /** The interval is measured from the beginning of this cycle to the beginning of the next. */
    private suspend fun runEngineLoop(
        refreshSeconds: Int,
        engineName: String,
        processItem: suspend (WatchlistItem) -> Unit
    ) {
        val targetIntervalMs = intervalMs(refreshSeconds)
        while (kotlin.coroutines.coroutineContext.isActive) {
            val cycleStartedAtNanos = System.nanoTime()
            try {
                if (isTradingDayProvider()) {
                    runWorkerPool(watchlistProvider(), engineName, processItem)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                DiagnosticLog.e(
                    "OH-ArchiveOutbox",
                    "Observation pair rejected due to invalid payload engine=$engineName",
                    invalid
                )
                return
            } catch (error: Exception) {
                errorLogger("${engineName}_CYCLE_FAILED", error)
            }

            val elapsedMs = (System.nanoTime() - cycleStartedAtNanos) / NANOS_PER_MILLI
            val remainingMs = targetIntervalMs - elapsedMs
            if (remainingMs > 0L) delay(remainingMs)
            // An overrun starts the next cycle immediately after this one completes.
        }
    }

    /** Fixed-size worker pool; one symbol failure is isolated to that symbol. */
    private suspend fun runWorkerPool(
        items: List<WatchlistItem>,
        engineName: String,
        processItem: suspend (WatchlistItem) -> Unit
    ) = coroutineScope {
        if (items.isEmpty()) return@coroutineScope
        val queue = Channel<WatchlistItem>(workerCount)
        try {
            repeat(workerCount) {
                launch {
                    for (item in queue) {
                        try {
                            processItem(item)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            errorLogger(
                                "${engineName}_SYMBOL_FAILED symbol=${item.symbol} insCode=${item.insCode}",
                                error
                            )
                        }
                    }
                }
            }
            items.forEach { queue.send(it) }
        } finally {
            queue.close()
        }
    }

    private suspend fun processFlow(item: WatchlistItem) {
        // Check before waiting for connection and again immediately before issuing API requests.
        val initialDate = WorkCalendarRepository.currentJalaliDate()
        if (!WorkCalendarRepository.isTradingDay(initialDate)) return
        ConnectionRecoveryController.awaitRequestPermission()

        val requestDate = WorkCalendarRepository.currentJalaliDate()
        if (requestDate != initialDate || !WorkCalendarRepository.isTradingDay(requestDate)) return
        val (best, price) = supervisorScope {
            val bestRequest = async { repository.fetchBestLimits(item.insCode) }
            val priceRequest = async { repository.fetchPriceInfo(item.insCode) }
            bestRequest.await() to priceRequest.await()
        }

        // Coordinator validates this API batch against Tehran's current date after daily reset.
        val results = ShortEngineDailyCoordinator.withTradingCycle(requestDate) {
            val timestamp = System.currentTimeMillis()
            val shortResult = flowEngine.process(item.symbol, item.insCode, best, price, timestamp)
            val midResult = midEngineCoordinator.onFlowShortResult(shortResult, flowMidRefreshSeconds.value)
            shortResult to midResult
        }
        if (results != null) {
            enqueueFlowObservations(item, results.first, results.second)
        }
    }

    private suspend fun processSmart(item: WatchlistItem) {
        val initialDate = WorkCalendarRepository.currentJalaliDate()
        if (!WorkCalendarRepository.isTradingDay(initialDate)) return
        ConnectionRecoveryController.awaitRequestPermission()

        val requestDate = WorkCalendarRepository.currentJalaliDate()
        if (requestDate != initialDate || !WorkCalendarRepository.isTradingDay(requestDate)) return
        val (best, price, client) = supervisorScope {
            val bestRequest = async { repository.fetchBestLimits(item.insCode) }
            val priceRequest = async { repository.fetchPriceInfo(item.insCode) }
            val clientRequest = async { repository.fetchClientType(item.insCode) }
            Triple(bestRequest.await(), priceRequest.await(), clientRequest.await())
        }

        // Coordinator validates this API batch against Tehran's current date after daily reset.
        val results = ShortEngineDailyCoordinator.withTradingCycle(requestDate) {
            val timestamp = System.currentTimeMillis()
            val shortResult = smartMoneyEngine.process(
                item.symbol, item.insCode, best, price, client, timestamp
            )
            val midResult = midEngineCoordinator.onSmartMoneyShortResult(
                shortResult, smartMoneyMidRefreshSeconds.value
            )
            shortResult to midResult
        }
        if (results != null) {
            enqueueSmartMoneyObservations(item, results.first, results.second)
        }
    }

    private suspend fun enqueueFlowObservations(
        item: WatchlistItem,
        shortResult: ir.miaad.optionheatmap.core.monitor.FlowEngineResult,
        midResult: ir.miaad.optionheatmap.core.monitor.FlowMidResult
    ) {
        val queues = archiveOutboxQueues ?: return
        val position = ArchiveTimePolicy.positionAt(shortResult.timestampMs) ?: return
        val snapshot = ArchiveSymbolSnapshot(
            day = position.day,
            insCode = shortResult.insCode,
            symbol = shortResult.symbol,
            fullName = item.fullName,
            orderIndex = watchlistProvider().indexOfFirst { it.insCode == item.insCode }.takeIf { it >= 0 }
        )
        val shortObservation = EngineObservation.create(
            engineType = ArchiveEngineType.FLOW_SHORT,
            timestampMs = shortResult.timestampMs,
            score = shortResult.metrics.score,
            bias = shortResult.metrics.bias,
            price = shortResult.price,
            symbol = shortResult.symbol,
            insCode = shortResult.insCode
        )
        val midObservation = EngineObservation.create(
            engineType = ArchiveEngineType.FLOW_MID,
            timestampMs = midResult.timestampMs,
            score = midResult.metrics.score,
            bias = midResult.metrics.bias,
            price = midResult.price,
            symbol = midResult.symbol,
            insCode = midResult.insCode
        )
        enqueueObservationPair("FLOW", snapshot) {
            queues.enqueueFlowPair(shortObservation, midObservation, snapshot)
        }
    }

    private suspend fun enqueueSmartMoneyObservations(
        item: WatchlistItem,
        shortResult: ir.miaad.optionheatmap.core.monitor.SmartMoneyEngineResult,
        midResult: ir.miaad.optionheatmap.core.monitor.SmartMoneyMidResult
    ) {
        val queues = archiveOutboxQueues ?: return
        val position = ArchiveTimePolicy.positionAt(shortResult.timestampMs) ?: return
        val snapshot = ArchiveSymbolSnapshot(
            day = position.day,
            insCode = shortResult.insCode,
            symbol = shortResult.symbol,
            fullName = item.fullName,
            orderIndex = watchlistProvider().indexOfFirst { it.insCode == item.insCode }.takeIf { it >= 0 }
        )
        val shortObservation = EngineObservation.create(
            engineType = ArchiveEngineType.SMART_MONEY_SHORT,
            timestampMs = shortResult.timestampMs,
            score = shortResult.metrics.score,
            bias = shortResult.metrics.bias,
            price = shortResult.price,
            symbol = shortResult.symbol,
            insCode = shortResult.insCode
        )
        val midObservation = EngineObservation.create(
            engineType = ArchiveEngineType.SMART_MONEY_MID,
            timestampMs = midResult.timestampMs,
            score = midResult.metrics.score,
            bias = midResult.metrics.bias,
            price = midResult.price,
            symbol = midResult.symbol,
            insCode = midResult.insCode
        )
        enqueueObservationPair("SMART_MONEY", snapshot) {
            queues.enqueueSmartMoneyPair(shortObservation, midObservation, snapshot)
        }
    }

    /**
     * Retries the exact same observation IDs at most three times.
     * A persistent storage failure is logged and skipped so market polling can continue.
     */
    private suspend fun enqueueObservationPair(
        engineName: String,
        snapshot: ArchiveSymbolSnapshot,
        enqueue: suspend () -> List<ir.miaad.optionheatmap.core.archive.ArchiveEnqueueResult>
    ) {
        var retryDelayMs = INITIAL_ENQUEUE_RETRY_DELAY_MS
        repeat(MAX_ENQUEUE_ATTEMPTS) { attemptIndex ->
            val attempt = attemptIndex + 1
            try {
                val results = enqueue()
                val accepted = results.all {
                    it == ir.miaad.optionheatmap.core.archive.ArchiveEnqueueResult.ENQUEUED ||
                        it == ir.miaad.optionheatmap.core.archive.ArchiveEnqueueResult.ALREADY_QUEUED ||
                        it == ir.miaad.optionheatmap.core.archive.ArchiveEnqueueResult.ALREADY_COMMITTED
                }
                if (accepted) return

                val retryable = results.any {
                    it == ir.miaad.optionheatmap.core.archive.ArchiveEnqueueResult.CAPACITY_UNAVAILABLE
                }
                if (!retryable) {
                    DiagnosticLog.e(
                        "OH-ArchiveOutbox",
                        "Observation pair rejected engine=$engineName results=$results day=${snapshot.day.dayKey}"
                    )
                    return
                }
                if (attempt == MAX_ENQUEUE_ATTEMPTS) {
                    DiagnosticLog.e(
                        "OH-ArchiveOutbox",
                        "Observation pair skipped after $attempt attempts due to outbox capacity engine=$engineName results=$results day=${snapshot.day.dayKey}"
                    )
                    return
                }
                DiagnosticLog.w(
                    "OH-ArchiveOutbox",
                    "Observation pair waiting for outbox capacity engine=$engineName attempt=$attempt/$MAX_ENQUEUE_ATTEMPTS results=$results"
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                DiagnosticLog.e(
                    "OH-ArchiveOutbox",
                    "Observation pair rejected due to invalid payload engine=$engineName day=${snapshot.day.dayKey}",
                    invalid
                )
                return
            } catch (error: Exception) {
                if (attempt == MAX_ENQUEUE_ATTEMPTS) {
                    DiagnosticLog.e(
                        "OH-ArchiveOutbox",
                        "Observation pair skipped after $attempt attempts; monitoring continues engine=$engineName",
                        error
                    )
                    return
                }
                DiagnosticLog.e(
                    "OH-ArchiveOutbox",
                    "Observation pair enqueue failed; retrying same IDs engine=$engineName attempt=$attempt/$MAX_ENQUEUE_ATTEMPTS",
                    error
                )
            }

            delay(retryDelayMs)
            retryDelayMs = (retryDelayMs * 2L).coerceAtMost(MAX_ENQUEUE_RETRY_DELAY_MS)
        }
    }

    private fun intervalMs(seconds: Int): Long =
        (seconds * 1_000.0 * intervalScale).toLong().coerceAtLeast(1L)

    private companion object {
        const val DEFAULT_WORKER_COUNT = 3
        const val NANOS_PER_MILLI = 1_000_000L
        const val MAX_ENQUEUE_ATTEMPTS = 3
        const val INITIAL_ENQUEUE_RETRY_DELAY_MS = 1_000L
        const val MAX_ENQUEUE_RETRY_DELAY_MS = 30_000L
    }
}
