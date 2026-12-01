package ir.miaad.optionheatmap.core.monitor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ShortEngineHistoryStoreTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private fun at(hour: Int, minute: Int): Long =
        LocalDate.of(2026, 12, 1).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun recordsReferenceMinuteBucketsOnlyDuringMarketWindow() {
        val symbol = "HISTORY-TEST-${System.nanoTime()}"
        val firstAt = at(9, 0)
        ShortEngineHistoryStore.recordFlowScore(symbol, 2.5, 100.0, firstAt)
        ShortEngineHistoryStore.recordFlowScore(symbol, -3.0, 101.0, firstAt + 1_000)
        ShortEngineHistoryStore.recordSmartScore(symbol, 0.2, 102.0, firstAt + 2_000)
        ShortEngineHistoryStore.recordSmartScore(symbol, -2.0, 103.0, firstAt + 3_000)

        val bucket = ShortEngineHistoryStore.buckets.value.getValue(symbol).getValue(15)
        assertEquals(2.5, bucket.flowBuyMax, 1e-9)
        assertEquals(1, bucket.flowBuyCount)
        assertEquals(3.0, bucket.flowSellMax, 1e-9)
        assertEquals(1, bucket.flowSellCount)
        assertEquals(2.0, bucket.smartSellMax, 1e-9)
        assertEquals(1, bucket.smartSellCount)
        assertEquals(0, bucket.smartBuyCount)
        assertEquals(406.0, bucket.priceSum, 1e-9)
        assertEquals(4, bucket.priceCount)

        ShortEngineHistoryStore.recordFlowScore(symbol, 5.0, 104.0, at(12, 30))
        assertEquals(1, ShortEngineHistoryStore.buckets.value.getValue(symbol).size)
    }
}
