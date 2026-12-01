package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.network.BestLimitsResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartMoneyEngineTest {
    @Test
    fun shortSmartScoreUsesClientTypeAndReferenceThresholds() {
        val engine = SmartMoneyEngine()
        val best = BestLimitsResult(
            BestLimit1(100.0, 100.0, 101.0, 100.0),
            BestLimits5(listOf(OrderBookLevel(1, 100.0, 100.0, 1.0, 101.0, 100.0, 1.0), null, null, null, null))
        )
        val client = ClientTypeInfo(
            buyI = 100_000.0, sellI = 1_000.0,
            buyN = 10_000.0, sellN = 0.0,
            buyICount = 100.0, sellICount = 100.0
        )
        val first = PriceInfo(100.0, 100.0, 10_000.0)
        val second = PriceInfo(100.0, 100.0, 30_000.0)

        engine.process("نماد", "123", best, first, client, 1_000L)
        val result = engine.process("نماد", "123", best, second, client, 2_000L)

        assertEquals(100.0, result.metrics.power, 1e-9)
        assertEquals(99_000.0, result.metrics.indNet, 1e-9)
        assertEquals(5.2, result.metrics.score, 1e-9)
        assertTrue(result.metrics.absScore < 1.2)
        assertEquals("خرید کوتاه", result.metrics.bias)
    }
}
