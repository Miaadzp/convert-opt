package ir.miaad.optionheatmap.core.monitor

import androidx.room.withTransaction
import ir.miaad.optionheatmap.core.archive.ArchiveDatabase
import ir.miaad.optionheatmap.core.archive.MonitorSymbolAlertEntity
import ir.miaad.optionheatmap.core.archive.MonitorSymbolSnapshotEntity
import ir.miaad.optionheatmap.core.archive.MonitorSymbolSparkPointEntity
import android.content.Context
import ir.miaad.optionheatmap.core.data.MarketDataReceiver
import ir.miaad.optionheatmap.core.data.successfulData
import ir.miaad.optionheatmap.core.data.ApiAttemptStatus
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.network.ConnectionEndpointStatus

import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.data.InstrumentRepository
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.UUID
import java.time.ZoneId
import java.time.ZonedDateTime

enum class DataFreshness { WAITING, FRESH, STALE, ERROR }

data class ApiHealth(
    val status: DataFreshness = DataFreshness.WAITING,
    val lastSuccessMs: Long? = null,
    val message: String? = null,
    /** Timestamp of the latest endpoint attempt; intentionally not restored from persisted history. */
    val lastAttemptMs: Long? = null
)

fun ApiHealth.hasRecentError(nowMs: Long, maxAgeMs: Long): Boolean {
    if (status != DataFreshness.ERROR || maxAgeMs < 0L) return false
    val attemptedAtMs = lastAttemptMs ?: return false
    val ageMs = nowMs - attemptedAtMs
    return ageMs in 0..maxAgeMs
}

data class MonitorSymbolSnapshot(
    val symbol: String,
    val insCode: String? = null,
    val price: PriceInfo? = null,
    val best: BestLimit1? = null,
    val limits: DayLimits? = null,
    val result: MonitorResult? = null,
    val tradable: Boolean? = null,
    val spark: List<Float> = emptyList(),
    /** Raw timestamped queue samples backing the monitor sparkline. */
    val queueHistory: List<Pair<Long, Double>> = emptyList(),
    val searchHealth: ApiHealth = ApiHealth(),
    val infoHealth: ApiHealth = ApiHealth(),
    val priceHealth: ApiHealth = ApiHealth(),
    val bestHealth: ApiHealth = ApiHealth(),
    val lastCompleteCycleMs: Long? = null,
    val bestLimits5: BestLimits5? = null
)

private data class RestoredMonitorData(
    val snapshot: MonitorSymbolSnapshotEntity,
    val sparkPoints: List<MonitorSymbolSparkPointEntity>,
    val alerts: List<MonitorSymbolAlertEntity>
)

private class MutableSymbolState(val item: WatchlistItem) {
    val symbol: String = item.symbol
    val insCode: String = item.insCode
    var price: PriceInfo? = null
    var best: BestLimit1? = null
    var bestLimits5: BestLimits5? = null
    var limits: DayLimits? = null
    var result: MonitorResult? = null
    var searchHealth = ApiHealth(DataFreshness.FRESH, System.currentTimeMillis())
    var infoHealth = ApiHealth()
    var priceHealth = ApiHealth()
    var bestHealth = ApiHealth()
    var lastCompleteCycleMs: Long? = null
    val queueHistory = ArrayList<Pair<Long, Double>>()
}

object MonitorDataStore {
    private const val TAG = "OH-DIAG-Store"
    private val states = LinkedHashMap<String, MutableSymbolState>()
    private val monitors = LinkedHashMap<String, SymbolMonitor>()
    private val repository = InstrumentRepository()
    private val receiver = MarketDataReceiver(repository)
    private val refreshMutex = Mutex()
    private val symbolSemaphore = Semaphore(15)
    private val restoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var restoreReady: CompletableDeferred<Unit>? = null
    private val restoredData = HashMap<String, RestoredMonitorData>()
    @Volatile private var archiveDatabase: ArchiveDatabase? = null
    @Volatile private var restoreScheduled = false
    @Volatile private var queueChartDateKey: String? = null
    private val lastQueueChartMinuteBySymbol = HashMap<String, Long>()

    fun initialize(context: Context) {
        MarketCycleStore.initialize(context)
        val database = try {
            ArchiveDatabase.getInstance(context)
        } catch (error: Exception) {
            DiagnosticLog.e(TAG, "SNAPSHOT_DATABASE_OPEN_FAILED", error)
            synchronized(this) {
                restoreReady = CompletableDeferred<Unit>().also { it.complete(Unit) }
            }
            return
        }
        archiveDatabase = database
        queueChartDateKey = WorkCalendarRepository.currentJalaliDate().key()
        val ready = synchronized(this) {
            if (restoreScheduled) return
            restoreScheduled = true
            CompletableDeferred<Unit>().also { restoreReady = it }
        }
        restoreScope.launch {
            try {
                restorePersistedSnapshots(database, ready)
            } catch (cancelled: CancellationException) {
                ready.complete(Unit)
                throw cancelled
            } catch (error: Exception) {
                DiagnosticLog.e(TAG, "SNAPSHOT_RESTORE_FAILED", error)
                ready.complete(Unit)
            }
        }
    }

    private suspend fun restorePersistedSnapshots(
        database: ArchiveDatabase,
        ready: CompletableDeferred<Unit>
    ) {
        try {
            refreshMutex.withLock {
                val dao = database.archiveDao()
                val todayKey = WorkCalendarRepository.currentJalaliDate().key()
                val restoredPoints = mutableListOf<MonitorSymbolSparkPointEntity>()
                dao.getAllMonitorSymbolSnapshots().forEach { snapshot ->
                    val todayPoints = dao.getMonitorSymbolSparkPoints(snapshot.insCode).filter {
                        WorkCalendarRepository.jalaliDateAt(it.timestampMs).key() == todayKey
                    }
                    restoredPoints.addAll(todayPoints)
                    restoredData[snapshot.insCode] = RestoredMonitorData(
                        snapshot = snapshot,
                        sparkPoints = todayPoints,
                        alerts = dao.getMonitorSymbolAlerts(snapshot.insCode)
                    )
                }
                database.withTransaction {
                    dao.deleteAllMonitorSymbolSparkPoints()
                    if (restoredPoints.isNotEmpty()) dao.insertMonitorSymbolSparkPoints(restoredPoints)
                }
                lastQueueChartMinuteBySymbol.clear()
                restoredPoints.groupBy { it.insCode }.forEach { (insCode, points) ->
                    lastQueueChartMinuteBySymbol[insCode] = points.maxOf { QueueChartSamplingPolicy.minuteBucket(it.timestampMs) }
                }
                queueChartDateKey = todayKey
                synchronizeWatchlistLocked()
                publishActiveSnapshots()
                DiagnosticLog.i(TAG, "SNAPSHOT_RESTORED active=${mutableSnapshots.value.size}")
            }
        } finally {
            ready.complete(Unit)
        }
    }
    private val mutableSnapshots = MutableStateFlow<List<MonitorSymbolSnapshot>>(emptyList())
    val snapshots: StateFlow<List<MonitorSymbolSnapshot>> = mutableSnapshots.asStateFlow()

    suspend fun updateAlertConfig(config: AlertConfig) {
        restoreReady?.await()
        refreshMutex.withLock { monitors.values.forEach { it.updateConfig(config) } }
    }

    suspend fun syncWatchlist() {
        restoreReady?.await()
        refreshMutex.withLock {
            synchronizeWatchlistLocked()
            publishActiveSnapshots()
        }
    }

    suspend fun refreshAll(forceInitial: Boolean = false) {
        restoreReady?.await()
        refreshMutex.withLock {
            synchronizeWatchlistLocked()
            val settings = SettingsRepository.settings.first()
            if (!settings.monitoringEnabled || !settings.monitoringRequested) {
                DiagnosticLog.i(TAG, "REFRESH_SKIPPED reason=monitoring_disabled")
                publishActiveSnapshots()
                return@withLock
            }

            val marketOpen = WorkCalendarRepository.isMarketWindowOpen()
            val tradingDay = WorkCalendarRepository.isTradingDay()
            if (forceInitial && marketOpen) {
                DiagnosticLog.i(TAG, "INITIAL_REFRESH_SKIPPED reason=market_open")
                publishActiveSnapshots()
                return@withLock
            }
            if (!forceInitial && !tradingDay) {
                DiagnosticLog.i(TAG, "REFRESH_SKIPPED reason=non_trading_day")
                publishActiveSnapshots()
                return@withLock
            }

            val cycleId = UUID.randomUUID().toString()
            val cycleStartedAt = System.currentTimeMillis()
            val activeItems = WatchlistRepository.items.value.filter { it.enabled }
            val dueItems = activeItems.filter {
                forceInitial || MarketCycleStore.shouldAttempt(it.insCode, cycleStartedAt)
            }

            DiagnosticLog.i(TAG, "REFRESH_START cycle_id=$cycleId initial=$forceInitial marketOpen=$marketOpen activeCount=${activeItems.size} eligibleCount=${activeItems.size} due=${dueItems.map { "${it.symbol}:${it.insCode}" }}")
            coroutineScope {
                dueItems.mapNotNull { item ->
                    val state = states[item.insCode] ?: return@mapNotNull null
                    async {
                        symbolSemaphore.withPermit {
                            try {
                                refreshSymbol(state, cycleId, cycleStartedAt)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                logFailure(item.symbol, "SymbolCycle", error)
                            }
                        }
                    }
                }.forEach { it.await() }
            }
            publishActiveSnapshots()
            DiagnosticLog.i(TAG, "SNAPSHOT_PUBLISHED count=${mutableSnapshots.value.size}")
            DiagnosticLog.i(TAG, "REFRESH_COMPLETE cycle_id=$cycleId durationMs=${System.currentTimeMillis() - cycleStartedAt} activeCount=${activeItems.size} dueCount=${dueItems.size}")
        }
        // Persist only after the completed symbol cycle has released refreshMutex.
        recordQueueMinute()
    }

    private fun synchronizeWatchlistLocked() {
        val allItems = WatchlistRepository.items.value
        val currentCodes = allItems.mapTo(HashSet()) { it.insCode }
        states.keys.filterNot { it in currentCodes }.forEach { code ->
            states.remove(code)
            monitors.remove(code)
            lastQueueChartMinuteBySymbol.remove(code)
        }
        allItems.filter { it.enabled }.forEach { item ->
            if (!states.containsKey(item.insCode)) {
                val state = MutableSymbolState(item)
                restoredData.remove(item.insCode)?.let { restoreInto(state, it) }
                states[item.insCode] = state
                monitors[item.insCode] = SymbolMonitor(item.symbol)
            }
        }
    }

    /** Clears the active chart at Tehran midnight, even while market monitoring is stopped. */
    suspend fun resetQueueChartDayIfNeeded(nowMs: Long = System.currentTimeMillis()) {
        restoreReady?.await()
        refreshMutex.withLock { resetQueueChartDayLocked(nowMs) }
    }

    private suspend fun resetQueueChartDayLocked(nowMs: Long) {
        val todayKey = WorkCalendarRepository.jalaliDateAt(nowMs).key()
        if (!QueueChartSamplingPolicy.shouldReset(queueChartDateKey, todayKey)) return
        archiveDatabase?.archiveDao()?.deleteAllMonitorSymbolSparkPoints()
        states.values.forEach { it.queueHistory.clear() }
        lastQueueChartMinuteBySymbol.clear()
        queueChartDateKey = todayKey
        publishActiveSnapshots()
        DiagnosticLog.i(TAG, "QUEUE_CHART_DAY_RESET day=$todayKey")
    }

    /**
     * Persists one observation per symbol and Tehran-local minute.
     * The timestamp is read after acquiring refreshMutex, so a sampler waiting for
     * an in-flight market cycle uses the completed cycle's actual minute.
     */
    suspend fun recordQueueMinute() {
        restoreReady?.await()
        refreshMutex.withLock {
            val sampleTimeMs = System.currentTimeMillis()
            resetQueueChartDayLocked(sampleTimeMs)
            val todayKey = WorkCalendarRepository.jalaliDateAt(sampleTimeMs).key()

            states.values.forEach { state ->
                val lastAnalysis = state.lastCompleteCycleMs ?: return@forEach
                if (WorkCalendarRepository.jalaliDateAt(lastAnalysis).key() != todayKey) return@forEach
                if (!QueueChartSamplingPolicy.shouldPersistObservation(
                        lastQueueChartMinuteBySymbol[state.insCode],
                        lastAnalysis,
                        sampleTimeMs
                    )
                ) return@forEach
                val result = state.result ?: return@forEach
                val queueVolume = QueueChartSamplingPolicy.signedQueueVolume(result.side, result.queueVolume)
                QueueChartSamplingPolicy.updateLatestMinutePoint(
                    state.queueHistory,
                    lastAnalysis,
                    queueVolume
                )
                if (archiveDatabase != null) {
                    persistState(state, persistSparkPoints = true)
                    lastQueueChartMinuteBySymbol[state.insCode] =
                        QueueChartSamplingPolicy.minuteBucket(lastAnalysis)
                }
            }
            publishActiveSnapshots()
        }
    }

    private fun publishActiveSnapshots() {
        val activeItems = WatchlistRepository.items.value.filter { it.enabled }
        val published = activeItems.mapNotNull { states[it.insCode]?.snapshot() }
        mutableSnapshots.value = published
        val incomplete = published.filter { it.price == null || it.best == null || it.limits == null }
        val missingStates = activeItems.size - published.size
        when {
            activeItems.isEmpty() -> DiagnosticLog.w(TAG, "SNAPSHOT_HEALTH unavailable reason=no_enabled_watchlist_symbols")
            missingStates > 0 -> DiagnosticLog.e(TAG, "SNAPSHOT_HEALTH missingStates=$missingStates expected=${activeItems.size} published=${published.size}")
            incomplete.isNotEmpty() -> DiagnosticLog.w(TAG, "SNAPSHOT_HEALTH incomplete=${incomplete.size}/${activeItems.size} symbols=" +
                incomplete.joinToString { snapshot ->
                    "${snapshot.symbol}(price=${snapshot.price != null},best=${snapshot.best != null},limits=${snapshot.limits != null},priceStatus=${snapshot.priceHealth.status},bestStatus=${snapshot.bestHealth.status},infoStatus=${snapshot.infoHealth.status})"
                })
            else -> DiagnosticLog.i(TAG, "SNAPSHOT_HEALTH complete=${published.size}/${activeItems.size}")
        }
    }

    private suspend fun refreshSymbol(
        state: MutableSymbolState,
        cycleId: String,
        cycleStartedAtMs: Long
    ) {
        val insCode = state.insCode
        if (!WatchlistRepository.isActive(insCode) || !SettingsRepository.settings.first().monitoringEnabled) {
            DiagnosticLog.i(TAG, "SYMBOL_REFRESH_SKIPPED cycle_id=$cycleId symbol=${state.symbol} reason=inactive_or_monitor_off")
            return
        }
        val marketWindowOpen = WorkCalendarRepository.isMarketWindowOpen()
        if (!marketWindowOpen) {
            DiagnosticLog.i(TAG, "QUEUE_ANALYSIS_UNAVAILABLE cycle_id=$cycleId symbol=${state.symbol} reason=outside_market_window")
        }

        // Every attempt fetches all three endpoints afresh. Each successful endpoint is applied independently.
        val attempt = receiver.receive(cycleId, state.symbol, insCode, cycleStartedAtMs)
        ConnectionRecoveryController.reportMarketDataAttempt(
            listOf(
                ConnectionEndpointStatus(attempt.info.success, attempt.info.httpCode, attempt.info.errorMessage),
                ConnectionEndpointStatus(attempt.price.success, attempt.price.httpCode, attempt.price.errorMessage),
                ConnectionEndpointStatus(attempt.best.success, attempt.best.httpCode, attempt.best.errorMessage)
            )
        )
        val recoveryEligible = SettingsRepository.settings.first().monitoringEnabled
        MarketCycleStore.record(attempt, recoveryEligible)

        val previousInfoHealth = state.infoHealth
        val previousPriceHealth = state.priceHealth
        val previousBestHealth = state.bestHealth
        state.infoHealth = attempt.info.toHealth(previousInfoHealth.lastSuccessMs)
        state.priceHealth = attempt.price.toHealth(previousPriceHealth.lastSuccessMs)
        state.bestHealth = attempt.best.toHealth(previousBestHealth.lastSuccessMs)
        logAttemptTransition(state.symbol, "GetInstrumentInfo", previousInfoHealth, attempt.info)
        logAttemptTransition(state.symbol, "ClosingPriceInfo", previousPriceHealth, attempt.price)
        logAttemptTransition(state.symbol, "BestLimits", previousBestHealth, attempt.best)

        // Apply each successfully parsed endpoint independently. A failure in one
        // endpoint must not discard valid price or order-book data from its siblings.
        val successfulData = attempt.successfulData()
        successfulData.limits?.let { state.limits = it }
        successfulData.price?.let { state.price = it }
        successfulData.best?.let {
            state.best = it
            state.bestLimits5 = mergeBestLimits5(state.bestLimits5, successfulData.bestLimits5)
        }

        DiagnosticLog.i(
            TAG,
            "ENDPOINT_APPLY cycle_id=$cycleId symbol=${state.symbol} " +
                "infoApplied=${successfulData.limits != null} " +
                "priceApplied=${successfulData.price != null} " +
                "bestApplied=${successfulData.best != null} complete=${attempt.complete}"
        )
        DiagnosticLog.i(
            TAG,
            "ENDPOINT_HEALTH cycle_id=$cycleId symbol=${state.symbol} " +
                "info(success=${attempt.info.success},http=${attempt.info.httpCode},durationMs=${attempt.info.finishedAtMs - attempt.info.startedAtMs},error=${attempt.info.errorMessage}) " +
                "price(success=${attempt.price.success},http=${attempt.price.httpCode},durationMs=${attempt.price.finishedAtMs - attempt.price.startedAtMs},error=${attempt.price.errorMessage}) " +
                "best(success=${attempt.best.success},http=${attempt.best.httpCode},durationMs=${attempt.best.finishedAtMs - attempt.best.startedAtMs},error=${attempt.best.errorMessage})"
        )

        if (!attempt.complete) {
            DiagnosticLog.w(
                TAG,
                "SNAPSHOT_PARTIAL cycle_id=$cycleId symbol=${state.symbol} insCode=$insCode; valid endpoint data published, queue analysis skipped"
            )
            persistState(state)
            return
        }

        if (!recoveryEligible || !WatchlistRepository.isActive(insCode)) {
            DiagnosticLog.i(TAG, "SNAPSHOT_NOT_APPLIED cycle_id=$cycleId symbol=${state.symbol} reason=monitor_stopped")
            persistState(state)
            return
        }

        // Outside the exchange session, endpoint values may still be useful for display,
        // but queue analysis and alerts must not be generated from a closed-market book.
        if (!marketWindowOpen) {
            DiagnosticLog.i(TAG, "ANALYSIS_SKIPPED cycle_id=$cycleId symbol=${state.symbol} reason=outside_market_window")
            persistState(state)
            return
        }

        val now = attempt.cycleFinishedAtMs
        val limits = requireNotNull(attempt.limitsData)
        val price = requireNotNull(attempt.priceData)
        val best = requireNotNull(attempt.bestData)

        val tehran = ZonedDateTime.now(ZoneId.of("Asia/Tehran"))
        val input = MonitorInput(
            timeMs = now,
            best = best,
            info = price,
            limits = limits,
            preOpen = QueueLogic.isPreOpen(tehran.hour * 60 + tehran.minute)
        )
        val output = monitors.getValue(insCode).process(input)
        state.result = output
        state.lastCompleteCycleMs = now
        QueueChartSamplingPolicy.updateLatestMinutePoint(
            state.queueHistory,
            now,
            QueueChartSamplingPolicy.signedQueueVolume(output.side, output.queueVolume)
        )
        if (WatchlistRepository.isActive(insCode) && SettingsRepository.settings.first().monitoringEnabled) {
            AlertCenter.publish(output.alerts, insCode)
        }
        persistState(state)
        DiagnosticLog.i(
            TAG,
            "ANALYSIS_UPDATED cycle_id=$cycleId symbol=${state.symbol} insCode=$insCode time=$now " +
                "queueVolume=${output.queueVolume} queueChangePct=${output.queueChangePct} volumeMultiple=${output.volumeMultiple} " +
                "side=${output.side} tradable=${state.price?.cEtaval?.let { QueueLogic.isTradable(it) }} alerts=${output.alerts.size}"
        )
    }

    private fun ApiAttemptStatus.toHealth(previousSuccess: Long?): ApiHealth =
        if (success) ApiHealth(DataFreshness.FRESH, finishedAtMs, lastAttemptMs = finishedAtMs)
        else ApiHealth(
            DataFreshness.ERROR,
            previousSuccess,
            errorMessage ?: exceptionClass ?: "خطای نامشخص",
            lastAttemptMs = finishedAtMs
        )

    private fun logAttemptTransition(
        symbol: String,
        api: String,
        previous: ApiHealth,
        result: ApiAttemptStatus
    ) {
        if (result.success) {
            if (previous.status == DataFreshness.ERROR) {
                DiagnosticLog.i(TAG, "API_RECOVERED symbol=$symbol api=$api")
            }
            return
        }
        if (previous.status != DataFreshness.ERROR || previous.lastAttemptMs == null) {
            DiagnosticLog.e(
                TAG,
                "API_FAILURE symbol=$symbol api=$api url=${result.url} http=${result.httpCode ?: "UNAVAILABLE"} " +
                    "exception=${result.exceptionClass} message=${result.errorMessage} causes=${result.causeChain}"
            )
        }
    }

    private fun logResult(symbol: String, api: String, result: Result<*>) {
        result.fold(
            onSuccess = { DiagnosticLog.i(TAG, "API_SUCCESS symbol=$symbol api=$api") },
            onFailure = { logFailure(symbol, api, it) }
        )
    }

    private fun logFailure(symbol: String, api: String, error: Throwable) {
        val causes = generateSequence(error) { it.cause }
            .map { "${it.javaClass.name}: ${it.message}" }
            .joinToString(" <- ")
        DiagnosticLog.e(TAG, "SYMBOL_CYCLE_FAILED symbol=$symbol stage=$api exception=${error.javaClass.name} message=${error.message} causes=$causes\n${DiagnosticLog.stackTrace(error)}")
    }

    private fun ApiHealth.pending() = copy(
        status = if (lastSuccessMs == null) DataFreshness.WAITING else DataFreshness.STALE,
        message = null
    )

    private suspend fun <T> capture(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

    private fun <T> Result<T>.toHealth(now: Long, previousSuccess: Long?): ApiHealth =
        fold(
            onSuccess = { ApiHealth(DataFreshness.FRESH, now, lastAttemptMs = now) },
            onFailure = {
                ApiHealth(DataFreshness.ERROR, previousSuccess, it.message ?: "خطای نامشخص", lastAttemptMs = now)
            }
        )


    private fun restoreInto(state: MutableSymbolState, restored: RestoredMonitorData) {
        val row = restored.snapshot
        if (row.priceLastTrade != null && row.priceYesterday != null && row.priceTotalVolume != null) {
            state.price = PriceInfo(
                lastTrade = row.priceLastTrade,
                yesterday = row.priceYesterday,
                totalVolume = row.priceTotalVolume,
                cEtaval = row.priceCEtaval,
                lastTradeAtMs = row.priceLastTradeAtMs
            )
        }
        if (row.bestBidPrice != null && row.bestBidQty != null &&
            row.bestAskPrice != null && row.bestAskQty != null
        ) {
            state.best = BestLimit1(
                bidPrice = row.bestBidPrice,
                bidQty = row.bestBidQty,
                askPrice = row.bestAskPrice,
                askQty = row.bestAskQty
            )
        }
        if (row.limitsMaxPrice != null && row.limitsMinPrice != null) {
            state.limits = DayLimits(row.limitsMaxPrice, row.limitsMinPrice)
        }
        state.bestLimits5 = row.toBestLimits5()
        state.result = row.toMonitorResult(state.symbol, restored.alerts)
        state.searchHealth = row.searchHealth()
        state.infoHealth = row.infoHealth()
        state.priceHealth = row.priceHealth()
        state.bestHealth = row.bestHealth()
        state.lastCompleteCycleMs = row.lastCompleteCycleMs
        state.queueHistory.clear()
        state.queueHistory.addAll(restored.sparkPoints.map { it.timestampMs to it.queueVolume })
    }

    private fun MonitorSymbolSnapshotEntity.toBestLimits5(): BestLimits5? {
        val levels = listOf(
            if (level1Present) OrderBookLevel(level1Number ?: 1, level1BidPrice ?: 0.0, level1BidQty ?: 0.0, level1BidOrderCount ?: 0.0, level1AskPrice ?: 0.0, level1AskQty ?: 0.0, level1AskOrderCount ?: 0.0) else null,
            if (level2Present) OrderBookLevel(level2Number ?: 2, level2BidPrice ?: 0.0, level2BidQty ?: 0.0, level2BidOrderCount ?: 0.0, level2AskPrice ?: 0.0, level2AskQty ?: 0.0, level2AskOrderCount ?: 0.0) else null,
            if (level3Present) OrderBookLevel(level3Number ?: 3, level3BidPrice ?: 0.0, level3BidQty ?: 0.0, level3BidOrderCount ?: 0.0, level3AskPrice ?: 0.0, level3AskQty ?: 0.0, level3AskOrderCount ?: 0.0) else null,
            if (level4Present) OrderBookLevel(level4Number ?: 4, level4BidPrice ?: 0.0, level4BidQty ?: 0.0, level4BidOrderCount ?: 0.0, level4AskPrice ?: 0.0, level4AskQty ?: 0.0, level4AskOrderCount ?: 0.0) else null,
            if (level5Present) OrderBookLevel(level5Number ?: 5, level5BidPrice ?: 0.0, level5BidQty ?: 0.0, level5BidOrderCount ?: 0.0, level5AskPrice ?: 0.0, level5AskQty ?: 0.0, level5AskOrderCount ?: 0.0) else null
        )
        return if (levels.any { it != null }) BestLimits5(levels) else null
    }

    private fun MonitorSymbolSnapshotEntity.toMonitorResult(
        symbol: String,
        alertRows: List<MonitorSymbolAlertEntity>
    ): MonitorResult? {
        val side = resultSide?.let { runCatching { QueueSide.valueOf(it) }.getOrNull() } ?: return null
        val queue = resultQueueVolume ?: return null
        val alerts = alertRows.mapNotNull { row ->
            val kind = runCatching { AlertKind.valueOf(row.alertKind) }.getOrNull() ?: return@mapNotNull null
            val code = AlertCode.fromValue(row.alertCode) ?: return@mapNotNull null
            Alert(row.alertTimeMs, symbol, kind, row.alertText, code)
        }
        return MonitorResult(side, queue, resultQueueChangePct, resultVolumeMultiple, alerts)
    }

    private fun MonitorSymbolSnapshotEntity.searchHealth() =
        ApiHealth(dataFreshness(searchHealthStatus), searchHealthLastSuccessMs, searchHealthMessage)

    private fun MonitorSymbolSnapshotEntity.infoHealth() =
        ApiHealth(dataFreshness(infoHealthStatus), infoHealthLastSuccessMs, infoHealthMessage)

    private fun MonitorSymbolSnapshotEntity.priceHealth() =
        ApiHealth(dataFreshness(priceHealthStatus), priceHealthLastSuccessMs, priceHealthMessage)

    private fun MonitorSymbolSnapshotEntity.bestHealth() =
        ApiHealth(dataFreshness(bestHealthStatus), bestHealthLastSuccessMs, bestHealthMessage)

    private fun dataFreshness(value: String): DataFreshness =
        runCatching { DataFreshness.valueOf(value) }.getOrDefault(DataFreshness.WAITING)

    private suspend fun persistState(
        state: MutableSymbolState,
        persistSparkPoints: Boolean = false
    ) {
        val database = archiveDatabase ?: return
        val snapshot = state.snapshot()
        val dao = database.archiveDao()
        val levels = snapshot.bestLimits5?.levels ?: List(5) { null }
        val l1 = levels[0]
        val l2 = levels[1]
        val l3 = levels[2]
        val l4 = levels[3]
        val l5 = levels[4]
        val price = snapshot.price
        val best = snapshot.best
        val limits = snapshot.limits
        val result = snapshot.result
        val row = MonitorSymbolSnapshotEntity(
            insCode = state.insCode,
            symbol = state.symbol,
            priceLastTrade = price?.lastTrade,
            priceYesterday = price?.yesterday,
            priceTotalVolume = price?.totalVolume,
            priceCEtaval = price?.cEtaval,
            priceLastTradeAtMs = price?.lastTradeAtMs,
            bestBidPrice = best?.bidPrice,
            bestBidQty = best?.bidQty,
            bestAskPrice = best?.askPrice,
            bestAskQty = best?.askQty,
            limitsMaxPrice = limits?.maxPrice,
            limitsMinPrice = limits?.minPrice,
            resultSide = result?.side?.name,
            resultQueueVolume = result?.queueVolume,
            resultQueueChangePct = result?.queueChangePct,
            resultVolumeMultiple = result?.volumeMultiple,
            searchHealthStatus = snapshot.searchHealth.status.name,
            searchHealthLastSuccessMs = snapshot.searchHealth.lastSuccessMs,
            searchHealthMessage = snapshot.searchHealth.message,
            infoHealthStatus = snapshot.infoHealth.status.name,
            infoHealthLastSuccessMs = snapshot.infoHealth.lastSuccessMs,
            infoHealthMessage = snapshot.infoHealth.message,
            priceHealthStatus = snapshot.priceHealth.status.name,
            priceHealthLastSuccessMs = snapshot.priceHealth.lastSuccessMs,
            priceHealthMessage = snapshot.priceHealth.message,
            bestHealthStatus = snapshot.bestHealth.status.name,
            bestHealthLastSuccessMs = snapshot.bestHealth.lastSuccessMs,
            bestHealthMessage = snapshot.bestHealth.message,
            lastCompleteCycleMs = snapshot.lastCompleteCycleMs,
            level1Present = l1 != null, level1Number = l1?.number, level1BidPrice = l1?.bidPrice,
            level1BidQty = l1?.bidQty, level1BidOrderCount = l1?.bidOrderCount, level1AskPrice = l1?.askPrice,
            level1AskQty = l1?.askQty, level1AskOrderCount = l1?.askOrderCount,
            level2Present = l2 != null, level2Number = l2?.number, level2BidPrice = l2?.bidPrice,
            level2BidQty = l2?.bidQty, level2BidOrderCount = l2?.bidOrderCount, level2AskPrice = l2?.askPrice,
            level2AskQty = l2?.askQty, level2AskOrderCount = l2?.askOrderCount,
            level3Present = l3 != null, level3Number = l3?.number, level3BidPrice = l3?.bidPrice,
            level3BidQty = l3?.bidQty, level3BidOrderCount = l3?.bidOrderCount, level3AskPrice = l3?.askPrice,
            level3AskQty = l3?.askQty, level3AskOrderCount = l3?.askOrderCount,
            level4Present = l4 != null, level4Number = l4?.number, level4BidPrice = l4?.bidPrice,
            level4BidQty = l4?.bidQty, level4BidOrderCount = l4?.bidOrderCount, level4AskPrice = l4?.askPrice,
            level4AskQty = l4?.askQty, level4AskOrderCount = l4?.askOrderCount,
            level5Present = l5 != null, level5Number = l5?.number, level5BidPrice = l5?.bidPrice,
            level5BidQty = l5?.bidQty, level5BidOrderCount = l5?.bidOrderCount, level5AskPrice = l5?.askPrice,
            level5AskQty = l5?.askQty, level5AskOrderCount = l5?.askOrderCount
        )
        val sparkRows = if (persistSparkPoints) {
            state.queueHistory.takeLast(QueueChartSamplingPolicy.MAX_POINTS_PER_DAY).map { (timestamp, queue) ->
                MonitorSymbolSparkPointEntity(state.insCode, timestamp, queue)
            }
        } else null
        val alertRows = result?.alerts.orEmpty().map { alert ->
            MonitorSymbolAlertEntity(
                insCode = state.insCode,
                alertTimeMs = alert.timeMs,
                alertKind = alert.kind.name,
                alertText = alert.text,
                alertCode = alert.code.value
            )
        }
        database.withTransaction {
            dao.upsertMonitorSymbolSnapshot(row)
            if (sparkRows != null) {
                dao.deleteMonitorSymbolSparkPoints(state.insCode)
                if (sparkRows.isNotEmpty()) dao.insertMonitorSymbolSparkPoints(sparkRows)
            }
            dao.deleteMonitorSymbolAlerts(state.insCode)
            if (alertRows.isNotEmpty()) dao.insertMonitorSymbolAlerts(alertRows)
        }
    }

    private fun MutableSymbolState.snapshot(): MonitorSymbolSnapshot {
        val values = queueHistory.map { it.second }
        val max = values.maxOrNull() ?: 0.0
        val spark = if (max <= 0.0) values.map { 0f } else values.map { (it / max).toFloat().coerceIn(0f, 1f) }
        return MonitorSymbolSnapshot(
            symbol = symbol,
            insCode = insCode,
            price = price,
            best = best,
            limits = limits,
            result = result,
            tradable = price?.cEtaval?.let { QueueLogic.isTradable(it) },
            spark = spark,
            queueHistory = queueHistory.toList(),
            searchHealth = searchHealth,
            infoHealth = infoHealth,
            priceHealth = priceHealth,
            bestHealth = bestHealth,
            lastCompleteCycleMs = lastCompleteCycleMs,
            bestLimits5 = bestLimits5
        )
    }
}
