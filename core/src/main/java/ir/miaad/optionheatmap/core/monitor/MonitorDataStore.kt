package ir.miaad.optionheatmap.core.monitor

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
    val message: String? = null
)

data class MonitorSymbolSnapshot(
    val symbol: String,
    val insCode: String? = null,
    val price: PriceInfo? = null,
    val best: BestLimit1? = null,
    val limits: DayLimits? = null,
    val result: MonitorResult? = null,
    val tradable: Boolean? = null,
    val spark: List<Float> = emptyList(),
    val searchHealth: ApiHealth = ApiHealth(),
    val infoHealth: ApiHealth = ApiHealth(),
    val priceHealth: ApiHealth = ApiHealth(),
    val bestHealth: ApiHealth = ApiHealth(),
    val lastCompleteCycleMs: Long? = null,
    val bestLimits5: BestLimits5? = null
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
    private const val AFTER_HOURS_FRESH_TRADE_WINDOW_MS = 5 * 60_000L
    private val states = LinkedHashMap<String, MutableSymbolState>()
    private val monitors = LinkedHashMap<String, SymbolMonitor>()
    private val repository = InstrumentRepository()
    private val receiver = MarketDataReceiver(repository)
    private val refreshMutex = Mutex()
    private val symbolSemaphore = Semaphore(15)

    fun initialize(context: Context) {
        MarketCycleStore.initialize(context)
    }
    private val mutableSnapshots = MutableStateFlow<List<MonitorSymbolSnapshot>>(emptyList())
    val snapshots: StateFlow<List<MonitorSymbolSnapshot>> = mutableSnapshots.asStateFlow()

    /**
     * During a trading day, every symbol is eligible inside the market session.
     * Outside the session, only symbols with a trade in the last five phone-clock
     * minutes remain eligible. Holidays never run periodic monitoring.
     */
    fun shouldMonitorSymbol(
        insCode: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val date = WorkCalendarRepository.jalaliDateAt(nowMs)
        if (!WorkCalendarRepository.isTradingDay(date)) return false

        val tehranNow = WorkCalendarRepository.tehranDateTimeAt(nowMs)
        if (WorkCalendarRepository.isMarketWindowOpen(tehranNow)) return true

        val lastTradeAtMs = mutableSnapshots.value
            .firstOrNull { it.insCode == insCode }
            ?.price
            ?.lastTradeAtMs
            ?: return false
        val ageMs = nowMs - lastTradeAtMs
        return ageMs >= 0L && ageMs < AFTER_HOURS_FRESH_TRADE_WINDOW_MS
    }

    suspend fun updateAlertConfig(config: AlertConfig) {
        refreshMutex.withLock { monitors.values.forEach { it.updateConfig(config) } }
    }

    suspend fun syncWatchlist() {
        refreshMutex.withLock {
            synchronizeWatchlistLocked()
            publishActiveSnapshots()
        }
    }

    suspend fun refreshAll(forceInitial: Boolean = false) {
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
            val eligibleItems = when {
                forceInitial || marketOpen -> activeItems
                else -> activeItems.filter { shouldMonitorSymbol(it.insCode, cycleStartedAt) }
            }
            val dueItems = eligibleItems.filter {
                forceInitial || MarketCycleStore.shouldAttempt(it.insCode, cycleStartedAt)
            }

            DiagnosticLog.i(TAG, "REFRESH_START cycle_id=$cycleId initial=$forceInitial marketOpen=$marketOpen activeCount=${activeItems.size} eligibleCount=${eligibleItems.size} due=${dueItems.map { "${it.symbol}:${it.insCode}" }}")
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
    }

    private fun synchronizeWatchlistLocked() {
        val allItems = WatchlistRepository.items.value
        val currentCodes = allItems.mapTo(HashSet()) { it.insCode }
        states.keys.filterNot { it in currentCodes }.forEach { code ->
            states.remove(code)
            monitors.remove(code)
        }
        allItems.filter { it.enabled }.forEach { item ->
            if (!states.containsKey(item.insCode)) {
                states[item.insCode] = MutableSymbolState(item)
                monitors[item.insCode] = SymbolMonitor(item.symbol)
            }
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

        state.infoHealth = attempt.info.toHealth(state.infoHealth.lastSuccessMs)
        state.priceHealth = attempt.price.toHealth(state.priceHealth.lastSuccessMs)
        state.bestHealth = attempt.best.toHealth(state.bestHealth.lastSuccessMs)

        // Apply each successfully parsed endpoint independently. A failure in one
        // endpoint must not discard valid price or order-book data from its siblings.
        val successfulData = attempt.successfulData()
        successfulData.limits?.let { state.limits = it }
        successfulData.price?.let { state.price = it }
        successfulData.best?.let {
            state.best = it
            state.bestLimits5 = successfulData.bestLimits5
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
            logAttemptFailure(state.symbol, "GetInstrumentInfo", attempt.info)
            logAttemptFailure(state.symbol, "ClosingPriceInfo", attempt.price)
            logAttemptFailure(state.symbol, "BestLimits", attempt.best)
            DiagnosticLog.w(
                TAG,
                "SNAPSHOT_PARTIAL cycle_id=$cycleId symbol=${state.symbol} insCode=$insCode; valid endpoint data published, queue analysis skipped"
            )
            return
        }

        if (!recoveryEligible || !WatchlistRepository.isActive(insCode)) {
            DiagnosticLog.i(TAG, "SNAPSHOT_NOT_APPLIED cycle_id=$cycleId symbol=${state.symbol} reason=monitor_stopped")
            return
        }

        // Outside the exchange session, endpoint values may still be useful for display,
        // but queue analysis and alerts must not be generated from a closed-market book.
        if (!marketWindowOpen) {
            DiagnosticLog.i(TAG, "ANALYSIS_SKIPPED cycle_id=$cycleId symbol=${state.symbol} reason=outside_market_window")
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
        state.queueHistory.add(now to output.queueVolume)
        while (state.queueHistory.size > 225) state.queueHistory.removeAt(0)
        if (WatchlistRepository.isActive(insCode) && SettingsRepository.settings.first().monitoringEnabled) {
            AlertCenter.publish(output.alerts, insCode)
        }
        DiagnosticLog.i(
            TAG,
            "ANALYSIS_UPDATED cycle_id=$cycleId symbol=${state.symbol} insCode=$insCode time=$now " +
                "queueVolume=${output.queueVolume} queueChangePct=${output.queueChangePct} volumeMultiple=${output.volumeMultiple} " +
                "side=${output.side} tradable=${state.price?.cEtaval?.let { QueueLogic.isTradable(it) }} alerts=${output.alerts.size}"
        )
    }

    private fun ApiAttemptStatus.toHealth(previousSuccess: Long?): ApiHealth =
        if (success) ApiHealth(DataFreshness.FRESH, finishedAtMs)
        else ApiHealth(DataFreshness.ERROR, previousSuccess, errorMessage ?: exceptionClass ?: "خطای نامشخص")

    private fun logAttemptFailure(symbol: String, api: String, result: ApiAttemptStatus) {
        if (result.success) return
        DiagnosticLog.e(
            TAG,
            "API_FAILURE symbol=$symbol api=$api url=${result.url} http=${result.httpCode ?: "UNAVAILABLE"} " +
                "exception=${result.exceptionClass} message=${result.errorMessage} causes=${result.causeChain}"
        )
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
            onSuccess = { ApiHealth(DataFreshness.FRESH, now) },
            onFailure = { ApiHealth(DataFreshness.ERROR, previousSuccess, it.message ?: "خطای نامشخص") }
        )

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
            searchHealth = searchHealth,
            infoHealth = infoHealth,
            priceHealth = priceHealth,
            bestHealth = bestHealth,
            lastCompleteCycleMs = lastCompleteCycleMs,
            bestLimits5 = bestLimits5
        )
    }
}
