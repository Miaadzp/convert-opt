package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.network.BestLimitsResult
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class FlowEngineTest {
    @Test
    fun shortFlowScoreMatchesReferenceWindowWeightsAndMultiplier() {
        val engine = FlowEngine()
        fun source(bidQty: Double): BestLimitsResult {
            val first = OrderBookLevel(1, 100.0, bidQty, 1.0, 101.0, 100.0, 1.0)
            return BestLimitsResult(
                BestLimit1(100.0, bidQty, 101.0, 100.0),
                BestLimits5(listOf(first, null, null, null, null))
            )
        }
        val info = PriceInfo(lastTrade = 100.0, yesterday = 100.0, totalVolume = 1_000.0)
        engine.process("نماد", "123", source(100.0), info, 1_000L)
        val result = engine.process("نماد", "123", source(200.0), info, 2_000L)

        assertEquals(100.0, result.metrics.ofi, 1e-9)
        assertEquals(100.0, result.metrics.multiLevelOfi, 1e-9)
        assertEquals(100.0 / 150.0, result.metrics.ofiN, 1e-9)
        assertEquals(1.0 / 3.0, result.metrics.voi, 1e-9)
        assertEquals(8.241666666666667, result.metrics.score, 1e-8)
        assertEquals("خرید کوتاه", result.metrics.bias)
    }
}
