package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.network.BestLimitsResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** Pure short-window order-flow calculation ported from v2.9; mid-engine hooks are intentionally absent. */
class FlowEngine {
    private data class Level(val bidP: Double, val bidQ: Double, val askP: Double, val askQ: Double)
    private data class Book(
        val levels: List<Level?>,
        val bidQ: Double,
        val askQ: Double,
        val bidP: Double,
        val askP: Double,
        val depthBid: Double,
        val depthAsk: Double
    )
    private data class Sample(val t: Long, val ofiN: Double)

    private class State {
        var previousBook: Book? = null
        var previousVolume = 0.0
        var previousPrice = 0.0
        val history = ArrayList<Sample>()
    }

    private val states = HashMap<String, State>()
    private val mutableResults = MutableStateFlow<Map<String, FlowEngineResult>>(emptyMap())
    val results: StateFlow<Map<String, FlowEngineResult>> = mutableResults.asStateFlow()

    @Synchronized
    internal fun resetDailyState() {
        states.clear()
        mutableResults.value = emptyMap()
    }

    @Synchronized
    internal fun process(symbol: String, insCode: String, source: BestLimitsResult, info: PriceInfo, timestampMs: Long): FlowEngineResult {
        val state = states.getOrPut(insCode) { State() }
        val book = source.toBook()
        val previous = state.previousBook
        state.previousBook = book

        val (ofi, _, _) = ofiIncrement(previous, book)
        val multiLevelOfi = multiLevelOfi(previous, book)
        val voi = voi(book)
        val ofiN = ofiNorm(ofi, book)
        val traded = max(0.0, info.totalVolume - state.previousVolume)
        state.previousVolume = info.totalVolume
        val priceDirection = if (state.previousPrice > 0.0 && info.lastTrade > 0.0) sign(info.lastTrade - state.previousPrice) else 0.0
        state.previousPrice = info.lastTrade

        state.history.add(Sample(timestampMs, ofiN))
        while (state.history.isNotEmpty() && timestampMs - state.history.first().t > 320_000L) state.history.removeAt(0)
        fun sumWindow(windowMs: Long): Double {
            var total = 0.0
            for (index in state.history.indices.reversed()) {
                val sample = state.history[index]
                if (timestampMs - sample.t > windowMs) break
                total += sample.ofiN
            }
            return total
        }
        val w10 = sumWindow(15_000L)
        val w60 = sumWindow(70_000L)
        val w5m = sumWindow(320_000L)

        var score = 0.0
        score += (w10 * 8.0).coerceIn(-3.0, 3.0)
        score += (w60 * 4.0).coerceIn(-2.5, 2.5)
        score += (w5m * 1.5).coerceIn(-1.5, 1.5)
        score += (voi * 2.0).coerceIn(-1.5, 1.5)
        if (traded > 0.0) {
            val averageDepth = max(1.0, (book.depthBid + book.depthAsk) / 2.0)
            score += ((traded / averageDepth) * priceDirection).coerceIn(-1.0, 1.0)
        }
        if (sign(ofiN) == sign(voi) && abs(ofiN) > 0.05) score *= 1.15
        score = score.coerceIn(-10.0, 10.0)
        val bias = when {
            score >= 2.2 -> "خرید کوتاه"
            score <= -2.2 -> "فروش کوتاه"
            else -> "خنثی"
        }

        val result = FlowEngineResult(
            symbol, insCode, timestampMs, info.lastTrade, info.totalVolume,
            FlowEngineMetrics(
                ofi, ofiN, multiLevelOfi, voi, traded, w10, w60, w5m, score, bias,
                book.bidQ, book.askQ, book.depthBid, book.depthAsk
            )
        )
        mutableResults.value = mutableResults.value + (insCode to result)
        ShortEngineHistoryStore.recordFlowScore(symbol, score, info.lastTrade, timestampMs)
        return result
    }

    private fun BestLimitsResult.toBook(): Book {
        val levels = bestLimits5?.levels?.map { row ->
            row?.let { Level(it.bidPrice, it.bidQty, it.askPrice, it.askQty) }
        } ?: listOf(Level(bestLimit1.bidPrice, bestLimit1.bidQty, bestLimit1.askPrice, bestLimit1.askQty))
        val depthBid = levels.sumOf { it?.bidQ ?: 0.0 }
        val depthAsk = levels.sumOf { it?.askQ ?: 0.0 }
        return Book(
            levels, bestLimit1.bidQty, bestLimit1.askQty, bestLimit1.bidPrice, bestLimit1.askPrice,
            depthBid, depthAsk
        )
    }

    private fun ofiIncrement(previous: Book?, current: Book): Triple<Double, Double, Double> {
        if (previous == null) return Triple(0.0, 0.0, 0.0)
        var eBid = 0.0
        var eAsk = 0.0
        eBid = when {
            current.bidP > previous.bidP + 1e-9 -> current.bidQ
            current.bidP < previous.bidP - 1e-9 -> -previous.bidQ
            else -> current.bidQ - previous.bidQ
        }
        eAsk = when {
            current.askP < previous.askP - 1e-9 -> current.askQ
            current.askP > previous.askP + 1e-9 -> -previous.askQ
            else -> current.askQ - previous.askQ
        }
        return Triple(eBid - eAsk, eBid, eAsk)
    }

    private fun multiLevelOfi(previous: Book?, current: Book): Double {
        if (previous == null) return 0.0
        val weights = doubleArrayOf(1.0, 0.5, 0.3, 0.2, 0.1)
        var sum = 0.0
        var weightSum = 0.0
        for (index in 0 until 5) {
            val p = previous.levels.getOrNull(index) ?: continue
            val c = current.levels.getOrNull(index) ?: continue
            val pBook = Book(listOf(p), p.bidQ, p.askQ, p.bidP, p.askP, p.bidQ, p.askQ)
            val cBook = Book(listOf(c), c.bidQ, c.askQ, c.bidP, c.askP, c.bidQ, c.askQ)
            sum += weights[index] * ofiIncrement(pBook, cBook).first
            weightSum += weights[index]
        }
        return if (weightSum > 0.0) sum / weightSum else 0.0
    }

    private fun voi(book: Book): Double {
        val depth = book.depthBid + book.depthAsk
        return if (depth > 0.0) (book.depthBid - book.depthAsk) / depth else 0.0
    }

    private fun ofiNorm(ofi: Double, book: Book): Double =
        ofi / max(1.0, (book.bidQ + book.askQ) / 2.0)
}
