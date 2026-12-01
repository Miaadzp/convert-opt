package ir.miaad.optionheatmap.core.data

import ir.miaad.optionheatmap.core.data.MarketDataRequestCoordinator
import ir.miaad.optionheatmap.core.monitor.BestLimit1
import ir.miaad.optionheatmap.core.monitor.BestLimits5
import ir.miaad.optionheatmap.core.monitor.DayLimits
import ir.miaad.optionheatmap.core.monitor.PriceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

data class ApiAttemptStatus(
    val success: Boolean,
    val httpCode: Int?,
    val url: String,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val exceptionClass: String? = null,
    val errorMessage: String? = null,
    val causeChain: String? = null
)

data class MarketSnapshotAttempt(
    val cycleId: String,
    val symbol: String,
    val insCode: String,
    val cycleStartedAtMs: Long,
    val cycleFinishedAtMs: Long,
    val info: ApiAttemptStatus,
    val price: ApiAttemptStatus,
    val best: ApiAttemptStatus,
    val limitsData: DayLimits?,
    val priceData: PriceInfo?,
    val bestData: BestLimit1?,
    val bestLimits5Data: BestLimits5? = null
) {
    val complete: Boolean get() = info.success && price.success && best.success
}

/** Only data backed by a successful endpoint parse is eligible for state application. */
data class SuccessfulMarketData(
    val limits: DayLimits? = null,
    val price: PriceInfo? = null,
    val best: BestLimit1? = null,
    val bestLimits5: BestLimits5? = null
)

fun MarketSnapshotAttempt.successfulData(): SuccessfulMarketData = SuccessfulMarketData(
    limits = limitsData.takeIf { info.success },
    price = priceData.takeIf { price.success },
    best = bestData.takeIf { best.success },
    bestLimits5 = bestLimits5Data.takeIf { best.success }
)

class MarketDataReceiver(private val repository: InstrumentRepository = InstrumentRepository()) {
    suspend fun receive(
        cycleId: String,
        symbol: String,
        insCode: String,
        cycleStartedAtMs: Long
    ): MarketSnapshotAttempt = coroutineScope {
        val info = async { call("Instrument/GetInstrumentInfo/$insCode") { repository.fetchDayLimits(insCode) } }
        val price = async { call("ClosingPrice/GetClosingPriceInfo/$insCode") { repository.fetchPriceInfo(insCode) } }
        val best = async { call("BestLimits/$insCode") { repository.fetchBestLimits(insCode) } }

        val infoResult = info.await()
        val priceResult = price.await()
        val bestResult = best.await()
        MarketSnapshotAttempt(
            cycleId = cycleId,
            symbol = symbol,
            insCode = insCode,
            cycleStartedAtMs = cycleStartedAtMs,
            cycleFinishedAtMs = System.currentTimeMillis(),
            info = infoResult.status,
            price = priceResult.status,
            best = bestResult.status,
            limitsData = infoResult.data,
            priceData = priceResult.data,
            bestData = bestResult.data?.bestLimit1,
            bestLimits5Data = bestResult.data?.bestLimits5
        )
    }

    private data class Captured<T>(val data: T?, val status: ApiAttemptStatus)

    private suspend fun <T : Any> call(path: String, block: suspend () -> T): Captured<T> {
        val url = "https://cdn.tsetmc.com/api/$path"
        val started = System.currentTimeMillis()
        var value: T? = null
        var failure: Throwable? = null
        try {
            value = MarketDataRequestCoordinator.execute(path) { block() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = error
        }
        val trace = repository.requestTrace(path)
        val finished = System.currentTimeMillis()
        val causes = failure?.let { root ->
            generateSequence(root) { it.cause }
                .map { "${it.javaClass.name}: ${it.message}" }
                .joinToString(" <- ")
        }
        val status = ApiAttemptStatus(
            success = failure == null && value != null,
            httpCode = trace?.httpCode,
            url = url,
            startedAtMs = trace?.startedAtMs ?: started,
            finishedAtMs = finished,
            exceptionClass = failure?.javaClass?.name ?: trace?.exceptionClass,
            errorMessage = failure?.message ?: trace?.errorMessage,
            causeChain = causes ?: trace?.causeChain
        )
        return Captured(value, status)
    }
}
