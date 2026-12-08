package ir.miaad.optionheatmap.core.monitor

enum class QueueSide { BUY, SELL, NONE }

data class BestLimit1(
    val bidPrice: Double,
    val bidQty: Double,
    val askPrice: Double,
    val askQty: Double
)

data class OrderBookLevel(
    val number: Int,
    val bidPrice: Double,
    val bidQty: Double,
    val bidOrderCount: Double,
    val askPrice: Double,
    val askQty: Double,
    val askOrderCount: Double
)

data class BestLimits5(val levels: List<OrderBookLevel?>) {
    init {
        require(levels.size == 5) { "BestLimits5 must contain exactly five level slots" }
    }

    val depthBid: Double
        get() = levels.sumOf { it?.bidQty ?: 0.0 }

    val depthAsk: Double
        get() = levels.sumOf { it?.askQty ?: 0.0 }

    fun level(number: Int): OrderBookLevel? = levels.getOrNull(number - 1)
}

data class DayLimits(val maxPrice: Double, val minPrice: Double)

data class PriceInfo(
    val lastTrade: Double,
    val yesterday: Double,
    val totalVolume: Double,
    val cEtaval: String? = null,
    val lastTradeAtMs: Long? = null
)

data class MonitorInput(
    val timeMs: Long,
    val best: BestLimit1,
    val info: PriceInfo,
    val limits: DayLimits?,
    val preOpen: Boolean
)

/**
 * Applies only order-book levels present in the latest response.
 * Missing levels are retained from the previous snapshot instead of being erased.
 */
internal fun mergeBestLimits5(
    previous: BestLimits5?,
    incoming: BestLimits5?
): BestLimits5? {
    if (incoming == null) return previous
    val merged = incoming.levels.mapIndexed { index, level ->
        level ?: previous?.levels?.getOrNull(index)
    }
    return BestLimits5(merged)
}
