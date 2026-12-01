package ir.miaad.optionheatmap.core.monitor

data class ClientTypeInfo(
    val buyI: Double,
    val sellI: Double,
    val buyN: Double,
    val sellN: Double,
    val buyICount: Double,
    val sellICount: Double
) {
    val indNet: Double get() = buyI - sellI
    val legNet: Double get() = buyN - sellN
    val indPerBuy: Double get() = if (buyICount > 0.0) buyI / buyICount else 0.0
    val indPerSell: Double get() = if (sellICount > 0.0) sellI / sellICount else 0.0
}

data class FlowEngineMetrics(
    val ofi: Double,
    val ofiN: Double,
    val multiLevelOfi: Double,
    val voi: Double,
    val traded: Double,
    val ofi10: Double,
    val ofi60: Double,
    val ofi5m: Double,
    val score: Double,
    val bias: String,
    val bidQ: Double,
    val askQ: Double,
    val depthBid: Double,
    val depthAsk: Double
)

data class SmartMoneyEngineMetrics(
    val absScore: Double,
    val power: Double,
    val legNet: Double,
    val indNet: Double,
    val queueReal: String,
    val support: Boolean,
    val resist: Boolean,
    val priceChg: Double,
    val volDelta: Double,
    val buyI: Double,
    val sellI: Double,
    val buyN: Double,
    val sellN: Double,
    val indPerBuy: Double,
    val indPerSell: Double,
    val score: Double,
    val bias: String,
    val voi: Double
)

data class FlowEngineResult(
    val symbol: String,
    val insCode: String,
    val timestampMs: Long,
    val price: Double,
    val volume: Double,
    val metrics: FlowEngineMetrics
)

data class SmartMoneyEngineResult(
    val symbol: String,
    val insCode: String,
    val timestampMs: Long,
    val price: Double,
    val volume: Double,
    val metrics: SmartMoneyEngineMetrics
)
