package ir.miaad.optionheatmap.core.service

import ir.miaad.optionheatmap.core.data.InstrumentRepository
import ir.miaad.optionheatmap.core.data.MarketDataRequestCoordinator
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.monitor.FlowEngine
import ir.miaad.optionheatmap.core.monitor.ShortEngineRegistry
import ir.miaad.optionheatmap.core.monitor.SmartMoneyEngine
import ir.miaad.optionheatmap.core.network.ClientTypeApi
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Owns two independent, non-overlapping short-engine loops inside the existing service lifecycle. */
class ShortEngineScheduler(
    private val repository: InstrumentRepository = InstrumentRepository(),
    private val clientTypeApi: ClientTypeApi = ClientTypeApi(),
    val flowEngine: FlowEngine = ShortEngineRegistry.flow,
    val smartMoneyEngine: SmartMoneyEngine = ShortEngineRegistry.smartMoney
) {
    private var supervisor: Job? = null

    fun start(scope: CoroutineScope) {
        if (supervisor?.isActive == true) return
        supervisor = scope.launch {
            SettingsRepository.settings.collectLatest { settings ->
                if (!settings.monitoringEnabled) return@collectLatest
                coroutineScope {
                    launch { runFlowLoop(settings.flowRefreshSeconds) }
                    launch { runSmartLoop(settings.smartRefreshSeconds) }
                }
            }
        }
    }

    fun stop() {
        supervisor?.cancel()
        supervisor = null
    }

    private suspend fun runFlowLoop(refreshSeconds: Int) {
        while (kotlin.coroutines.coroutineContext.isActive) {
            val symbols = WatchlistRepository.items.value.filter { it.enabled }
            symbols.forEach { item ->
                try {
                    val best = MarketDataRequestCoordinator.execute("BestLimits/${item.insCode}") {
                        repository.fetchBestLimits(item.insCode)
                    }
                    val price = MarketDataRequestCoordinator.execute("ClosingPrice/GetClosingPriceInfo/${item.insCode}") {
                        repository.fetchPriceInfo(item.insCode)
                    }
                    flowEngine.process(item.symbol, item.insCode, best, price, System.currentTimeMillis())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DiagnosticLog.e(TAG, "FLOW_CYCLE_FAILED symbol=${item.symbol} insCode=${item.insCode}", error)
                }
            }
            delay(refreshSeconds * 1_000L)
        }
    }

    private suspend fun runSmartLoop(refreshSeconds: Int) {
        while (kotlin.coroutines.coroutineContext.isActive) {
            val symbols = WatchlistRepository.items.value.filter { it.enabled }
            symbols.forEach { item ->
                try {
                    val best = MarketDataRequestCoordinator.execute("BestLimits/${item.insCode}") {
                        repository.fetchBestLimits(item.insCode)
                    }
                    val price = MarketDataRequestCoordinator.execute("ClosingPrice/GetClosingPriceInfo/${item.insCode}") {
                        repository.fetchPriceInfo(item.insCode)
                    }
                    val client = MarketDataRequestCoordinator.execute("ClientType/GetClientType/${item.insCode}/1/0") {
                        clientTypeApi.getClientType(item.insCode)
                    }
                    smartMoneyEngine.process(item.symbol, item.insCode, best, price, client, System.currentTimeMillis())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // In particular, a failed ClientType request skips this cycle; no previous value is reused.
                    DiagnosticLog.e(TAG, "SMART_CYCLE_SKIPPED symbol=${item.symbol} insCode=${item.insCode}", error)
                }
            }
            delay(refreshSeconds * 1_000L)
        }
    }

    private companion object { const val TAG = "OH-ShortEngines" }
}
