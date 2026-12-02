package ir.miaad.optionheatmap.flowsmart

import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.FlowEngineMetrics
import ir.miaad.optionheatmap.core.monitor.FlowEngineResult
import ir.miaad.optionheatmap.core.monitor.FlowMidMetrics
import ir.miaad.optionheatmap.core.monitor.FlowMidResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowTablePresentationTest {
    @Test
    fun viewModeSwitchesBetweenShortAndCombinedColumnsOnly() {
        assertTrue(OrderFlowViewMode.SHORT.showsMidColumns.not())
        assertTrue(OrderFlowViewMode.SHORT_AND_MID.showsMidColumns)
        assertEquals(OrderFlowViewMode.SHORT_AND_MID, OrderFlowViewMode.SHORT.toggled())
        assertEquals(OrderFlowViewMode.SHORT, OrderFlowViewMode.SHORT_AND_MID.toggled())
    }

    @Test
    fun rowProjectionPreservesWatchlistOrderAndExcludesDisabledSymbols() {
        val watchlist = listOf(
            WatchlistItem("2", "نماد۲", "نماد دوم"),
            WatchlistItem("1", "نماد۱", "نماد اول"),
            WatchlistItem("3", "نماد۳", "نماد سوم", enabled = false)
        )

        val rows = projectFlowTableRows(watchlist, emptyMap(), emptyMap())

        assertEquals(listOf("نماد۲", "نماد۱"), rows.map { it.symbol })
        assertEquals(listOf("2", "1"), rows.map { it.insCode })
        assertTrue(rows.all { it.shortResult == null && it.midResult == null })
    }

    @Test
    fun rowProjectionUsesMatchingShortAndMidEngineResultsByInstrumentCode() {
        val watchlist = listOf(WatchlistItem("A", "الف", "نماد الف"))
        val short = FlowEngineResult(
            symbol = "الف", insCode = "A", timestampMs = 100L, price = 120.0, volume = 500.0,
            metrics = FlowEngineMetrics(1.0, 0.1, 0.2, 0.3, 10.0, 0.4, 0.5, 0.6, 2.5, "خرید کوتاه", 1.0, 2.0, 3.0, 4.0)
        )
        val mid = FlowMidResult(
            symbol = "الف", insCode = "A", timestampMs = 100L, price = 120.0,
            metrics = FlowMidMetrics(3.2, "خرید میانی", 1.0, 2.0, 2, 3, 0.4, 4)
        )

        val row = projectFlowTableRows(watchlist, mapOf("A" to short), mapOf("A" to mid)).single()

        assertSame(short, row.shortResult)
        assertSame(mid, row.midResult)
    }

    @Test
    fun midColorThresholdIncludesPositiveAndNegativeThreeOnly() {
        assertEquals(MidSignalTone.POSITIVE, midSignalTone(3.0))
        assertEquals(MidSignalTone.POSITIVE, midSignalTone(3.01))
        assertEquals(MidSignalTone.NEGATIVE, midSignalTone(-3.0))
        assertEquals(MidSignalTone.NEGATIVE, midSignalTone(-3.01))
        assertEquals(MidSignalTone.NEUTRAL, midSignalTone(2.99))
        assertEquals(MidSignalTone.NEUTRAL, midSignalTone(-2.99))
        assertEquals(MidSignalTone.NEUTRAL, midSignalTone(null))
        assertEquals(MidSignalTone.NEUTRAL, midSignalTone(Double.NaN))
    }
}
