package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.network.BestLimitsResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.log10

/** Pure short-window smart-money calculation ported from v2.9; no mid-engine hooks. */
class SmartMoneyEngine {
    private data class State(var previousPrice: Double = 0.0, var previousVolume: Double = 0.0)
    private val states = HashMap<String, State>()
    private val mutableResults = MutableStateFlow<Map<String, SmartMoneyEngineResult>>(emptyMap())
    val results: StateFlow<Map<String, SmartMoneyEngineResult>> = mutableResults.asStateFlow()

    @Synchronized
    internal fun resetDailyState() {
        states.clear()
        mutableResults.value = emptyMap()
    }

    @Synchronized
    internal fun process(
        symbol: String,
        insCode: String,
        source: BestLimitsResult,
        info: PriceInfo,
        client: ClientTypeInfo,
        timestampMs: Long
    ): SmartMoneyEngineResult {
        val state = states.getOrPut(insCode) { State() }
        val priceChange = if (state.previousPrice > 0.0) (info.lastTrade - state.previousPrice) / state.previousPrice * 100.0 else 0.0
        val volumeDelta = (info.totalVolume - state.previousVolume).coerceAtLeast(0.0)
        state.previousPrice = info.lastTrade
        state.previousVolume = info.totalVolume

        val absoluteScore = if (volumeDelta > 0.0 && abs(priceChange) < 0.12) {
            minOf(5.0, log10(1.0 + volumeDelta / 20_000.0) * 2.0)
        } else 0.0
        val power = if (client.indPerSell > 0.0) client.indPerBuy / client.indPerSell else if (client.indPerBuy > 0.0) 2.0 else 1.0
        val best = source.bestLimit1
        val queueReal = when {
            best.bidQty > 0.0 && best.askQty == 0.0 -> "صف خرید"
            best.askQty > 0.0 && best.bidQty == 0.0 -> "صف فروش"
            else -> "خنثی"
        }
        val support = queueReal == "صف فروش" && volumeDelta > 8_000.0 && priceChange > -0.15
        val resist = queueReal == "صف خرید" && volumeDelta > 8_000.0 && priceChange < 0.15

        var score = 0.0
        val individualTotal = abs(client.buyI) + abs(client.sellI) + 1.0
        score += ((client.indNet / individualTotal) * 5.0).coerceIn(-2.5, 2.5)
        if (power >= 1.6) score += 1.5 else if (power <= 0.65) score -= 1.5
        if (client.legNet > 0.0 && client.indNet > 0.0) score += 1.2
        if (client.legNet < 0.0 && client.indNet < 0.0) score -= 1.2
        if (absoluteScore >= 1.2) {
            if (client.indNet > 0.0 || support) score += 1.8
            else if (client.indNet < 0.0 || resist) score -= 1.8
        }
        val voi = source.bestLimits5?.let { limits ->
            val bidDepth = limits.depthBid
            val askDepth = limits.depthAsk
            val total = bidDepth + askDepth
            if (total > 0.0) (bidDepth - askDepth) / total else 0.0
        } ?: run {
            val total = best.bidQty + best.askQty
            if (total > 0.0) (best.bidQty - best.askQty) / total else 0.0
        }
        score += (voi * 2.2).coerceIn(-1.5, 1.5)
        score = score.coerceIn(-10.0, 10.0)
        val bias = when {
            score >= 2.0 -> "خرید کوتاه"
            score <= -2.0 -> "فروش کوتاه"
            else -> "خنثی"
        }

        val result = SmartMoneyEngineResult(
            symbol, insCode, timestampMs, info.lastTrade, info.totalVolume,
            SmartMoneyEngineMetrics(
                absoluteScore, power, client.legNet, client.indNet, queueReal, support, resist,
                priceChange, volumeDelta, client.buyI, client.sellI, client.buyN, client.sellN,
                client.indPerBuy, client.indPerSell, score, bias, voi
            )
        )
        mutableResults.value = mutableResults.value + (insCode to result)
        ShortEngineHistoryStore.recordSmartScore(symbol, score, info.lastTrade, timestampMs)
        return result
    }
}
