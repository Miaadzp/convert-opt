package ir.miaad.optionheatmap.flowsmart

import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.FlowEngineMetrics
import ir.miaad.optionheatmap.core.monitor.FlowEngineResult
import ir.miaad.optionheatmap.core.monitor.FlowMidMetrics
import ir.miaad.optionheatmap.core.monitor.FlowMidResult
import ir.miaad.optionheatmap.core.monitor.SmartMoneyEngineMetrics
import ir.miaad.optionheatmap.core.monitor.SmartMoneyEngineResult
import ir.miaad.optionheatmap.core.monitor.SmartMoneyMidMetrics
import ir.miaad.optionheatmap.core.monitor.SmartMoneyMidResult
import ir.miaad.optionheatmap.core.monitor.ShortEngineRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowTablePresentationTest {
    private val watchlist = listOf(
        WatchlistItem("B", "نمادب", "نماد ب"),
        WatchlistItem("A", "نمادالف", "نماد الف"),
        WatchlistItem("C", "نمادج", "نماد ج", enabled = false)
    )
    private val flowShortB = flowShort("B", "نام متفاوت")
    private val flowMidB = flowMid("B", "نام متفاوت")
    private val smartShortB = smartShort("B", "نام متفاوت")
    private val smartMidB = smartMid("B", "نام متفاوت")
    private val flowShortA = flowShort("A", "نمادالف")
    private val flowMidA = flowMid("A", "نمادالف")
    private val smartShortA = smartShort("A", "نمادالف")
    private val smartMidA = smartMid("A", "نمادالف")
    private val flowShorts = mapOf("B" to flowShortB, "A" to flowShortA)
    private val flowMids = mapOf("B" to flowMidB, "A" to flowMidA)
    private val smartShorts = mapOf("B" to smartShortB, "A" to smartShortA)
    private val smartMids = mapOf("B" to smartMidB, "A" to smartMidA)

    @Test fun shortModeProducesTwoRowsPerActiveSymbolInRequiredOrder() {
        val rows = project(OrderFlowViewMode.SHORT)
        assertEquals(4, rows.size)
        assertEquals(listOf(OrderFlowRowType.FLOW_SHORT, OrderFlowRowType.SMART_MONEY_SHORT, OrderFlowRowType.FLOW_SHORT, OrderFlowRowType.SMART_MONEY_SHORT), rows.map { it.type })
        assertEquals(listOf("B", "B", "A", "A"), rows.map { it.insCode })
    }

    @Test fun combinedModeProducesFourRowsPerActiveSymbolInRequiredOrder() {
        val rows = project(OrderFlowViewMode.SHORT_AND_MID)
        assertEquals(8, rows.size)
        assertEquals(listOf(
            OrderFlowRowType.FLOW_MID, OrderFlowRowType.FLOW_SHORT, OrderFlowRowType.SMART_MONEY_SHORT, OrderFlowRowType.SMART_MONEY_MID,
            OrderFlowRowType.FLOW_MID, OrderFlowRowType.FLOW_SHORT, OrderFlowRowType.SMART_MONEY_SHORT, OrderFlowRowType.SMART_MONEY_MID
        ), rows.map { it.type })
        assertEquals(listOf("B", "B", "B", "B", "A", "A", "A", "A"), rows.map { it.insCode })
    }

    @Test fun eachRowReceivesOnlyItsOwnEnginesResultMatchedByInsCode() {
        val rows = project(OrderFlowViewMode.SHORT_AND_MID).take(4)
        assertSame(flowMidB, rows[0].flowMidResult)
        assertSame(flowShortB, rows[1].flowShortResult)
        assertSame(smartShortB, rows[2].smartMoneyShortResult)
        assertSame(smartMidB, rows[3].smartMoneyMidResult)
        assertTrue(rows[0].flowShortResult == null && rows[0].smartMoneyMidResult == null)
        assertTrue(rows[1].flowMidResult == null && rows[1].smartMoneyShortResult == null)
        assertTrue(rows[2].flowShortResult == null && rows[2].flowMidResult == null)
        assertTrue(rows[3].smartMoneyShortResult == null && rows[3].flowMidResult == null)
    }

    @Test fun resultsWithMismatchedInstrumentIdentityAreNotAttached() {
        val rows = projectFlowTableRows(watchlist, OrderFlowViewMode.SHORT, mapOf("B" to flowShort("OTHER", "نمادب")), flowMids, smartShorts, smartMids)
        assertTrue(rows.first { it.type == OrderFlowRowType.FLOW_SHORT && it.insCode == "B" }.flowShortResult == null)
    }

    @Test fun activeSymbolsKeepWatchlistOrderAndDisabledSymbolsAreExcluded() {
        val rows = project(OrderFlowViewMode.SHORT_AND_MID)
        assertEquals(listOf("نمادب", "نمادب", "نمادب", "نمادب", "نمادالف", "نمادالف", "نمادالف", "نمادالف"), rows.map { it.symbol })
        assertFalse(rows.any { it.insCode == "C" })
    }

    @Test fun midColorThresholdIncludesPositiveAndNegativeThreeOnly() {
        assertEquals(SignalTone.POSITIVE, midSignalTone(3.0))
        assertEquals(SignalTone.POSITIVE, midSignalTone(3.01))
        assertEquals(SignalTone.NEGATIVE, midSignalTone(-3.0))
        assertEquals(SignalTone.NEGATIVE, midSignalTone(-3.01))
        assertEquals(SignalTone.NEUTRAL, midSignalTone(2.99))
        assertEquals(SignalTone.NEUTRAL, midSignalTone(-2.99))
        assertEquals(SignalTone.NEUTRAL, midSignalTone(null))
        assertEquals(SignalTone.NEUTRAL, midSignalTone(Double.NaN))
    }

    @Test fun shortRowsUseTheirOwnEngineColorThresholds() {
        assertEquals(SignalTone.POSITIVE, shortSignalTone(OrderFlowRowType.FLOW_SHORT, 2.2))
        assertEquals(SignalTone.NEGATIVE, shortSignalTone(OrderFlowRowType.FLOW_SHORT, -2.2))
        assertEquals(SignalTone.NEUTRAL, shortSignalTone(OrderFlowRowType.FLOW_SHORT, 2.19))
        assertEquals(SignalTone.POSITIVE, shortSignalTone(OrderFlowRowType.SMART_MONEY_SHORT, 2.0))
        assertEquals(SignalTone.NEGATIVE, shortSignalTone(OrderFlowRowType.SMART_MONEY_SHORT, -2.0))
        assertEquals(SignalTone.NEUTRAL, shortSignalTone(OrderFlowRowType.SMART_MONEY_SHORT, 1.99))
    }

    @Test fun combinedModeKeepsEmptyTimeframeCellsNeutralRegardlessOfOtherRowSignal() {
        val rows = project(OrderFlowViewMode.SHORT_AND_MID).take(4)

        val flowMidTones = flowTableCellTones(rows[0])
        assertEquals(SignalTone.NEUTRAL, flowMidTones.shortScore)
        assertEquals(SignalTone.NEUTRAL, flowMidTones.shortSignal)
        assertEquals(SignalTone.POSITIVE, flowMidTones.midScore)
        assertEquals(SignalTone.POSITIVE, flowMidTones.midSignal)

        val flowShortTones = flowTableCellTones(rows[1])
        assertEquals(SignalTone.POSITIVE, flowShortTones.shortScore)
        assertEquals(SignalTone.POSITIVE, flowShortTones.shortSignal)
        assertEquals(SignalTone.NEUTRAL, flowShortTones.midScore)
        assertEquals(SignalTone.NEUTRAL, flowShortTones.midSignal)

        val smartShortTones = flowTableCellTones(rows[2])
        assertEquals(SignalTone.POSITIVE, smartShortTones.shortScore)
        assertEquals(SignalTone.POSITIVE, smartShortTones.shortSignal)
        assertEquals(SignalTone.NEUTRAL, smartShortTones.midScore)
        assertEquals(SignalTone.NEUTRAL, smartShortTones.midSignal)

        val smartMidTones = flowTableCellTones(rows[3])
        assertEquals(SignalTone.NEUTRAL, smartMidTones.shortScore)
        assertEquals(SignalTone.NEUTRAL, smartMidTones.shortSignal)
        assertEquals(SignalTone.POSITIVE, smartMidTones.midScore)
        assertEquals(SignalTone.POSITIVE, smartMidTones.midSignal)
    }

    @Test fun switchingViewModeDoesNotMutateOrReplaceAnyEngineOutput() {
        project(OrderFlowViewMode.SHORT)
        project(OrderFlowViewMode.SHORT_AND_MID)
        project(OrderFlowViewMode.SHORT)
        assertSame(flowShortB, flowShorts["B"])
        assertSame(flowMidB, flowMids["B"])
        assertSame(smartShortB, smartShorts["B"])
        assertSame(smartMidB, smartMids["B"])
    }

    @Test fun viewModeToggleChangesOnlyThePresentationMode() {
        assertEquals(OrderFlowViewMode.SHORT_AND_MID, OrderFlowViewMode.SHORT.toggled())
        assertEquals(OrderFlowViewMode.SHORT, OrderFlowViewMode.SHORT_AND_MID.toggled())
    }

    @Test fun projectionDoesNotModifyRegisteredEngineStateFlows() {
        val flowShortState = ShortEngineRegistry.flow.results
        val flowMidState = ShortEngineRegistry.flowMid.results
        val smartShortState = ShortEngineRegistry.smartMoney.results
        val smartMidState = ShortEngineRegistry.smartMoneyMid.results
        val flowShortBefore = flowShortState.value
        val flowMidBefore = flowMidState.value
        val smartShortBefore = smartShortState.value
        val smartMidBefore = smartMidState.value
        projectFlowTableRows(watchlist, OrderFlowViewMode.SHORT, flowShortBefore, flowMidBefore, smartShortBefore, smartMidBefore)
        projectFlowTableRows(watchlist, OrderFlowViewMode.SHORT_AND_MID, flowShortBefore, flowMidBefore, smartShortBefore, smartMidBefore)
        assertSame(flowShortBefore, flowShortState.value)
        assertSame(flowMidBefore, flowMidState.value)
        assertSame(smartShortBefore, smartShortState.value)
        assertSame(smartMidBefore, smartMidState.value)
    }

    @Test fun smartMoneyShortModeKeepsEnabledWatchlistOrder() {
        val rows = projectSmartMoneyTableRows(watchlist, SmartMoneyViewMode.SHORT, smartShorts, smartMids)
        assertEquals(listOf("B", "A"), rows.map { it.insCode })
        assertSame(smartShortB, rows[0].shortResult)
        assertSame(smartShortA, rows[1].shortResult)
        assertTrue(rows.all { it.midResult == null })
    }

    @Test fun smartMoneyMidModeKeepsEnabledWatchlistOrder() {
        val rows = projectSmartMoneyTableRows(watchlist, SmartMoneyViewMode.MID, smartShorts, smartMids)
        assertEquals(listOf("B", "A"), rows.map { it.insCode })
        assertSame(smartMidB, rows[0].midResult)
        assertSame(smartMidA, rows[1].midResult)
        assertTrue(rows.all { it.shortResult == null })
    }

    @Test fun smartMoneyProjectionRejectsMismatchedInstrumentIdentity() {
        val rows = projectSmartMoneyTableRows(
            watchlist,
            SmartMoneyViewMode.SHORT,
            mapOf("B" to smartShort("OTHER", "نمادب")),
            smartMids
        )
        assertTrue(rows.first { it.insCode == "B" }.shortResult == null)
    }

    private fun project(mode: OrderFlowViewMode) = projectFlowTableRows(watchlist, mode, flowShorts, flowMids, smartShorts, smartMids)
    private fun flowShort(code: String, symbol: String) = FlowEngineResult(symbol, code, 100L, 120.0, 500.0, FlowEngineMetrics(1.0, 0.1, 0.2, 0.3, 10.0, 0.4, 0.5, 0.6, 2.5, "خرید کوتاه", 1.0, 2.0, 3.0, 4.0))
    private fun flowMid(code: String, symbol: String) = FlowMidResult(symbol, code, 100L, 120.0, FlowMidMetrics(3.2, "خرید میانی", 1.0, 2.0, 2, 3, 0.4, 4))
    private fun smartShort(code: String, symbol: String) = SmartMoneyEngineResult(symbol, code, 100L, 120.0, 500.0, SmartMoneyEngineMetrics(1.2, 1.8, 20.0, 30.0, "خنثی", false, false, 0.1, 100.0, 50.0, 20.0, 15.0, 5.0, 10.0, 4.0, 2.5, "خرید کوتاه", 0.2))
    private fun smartMid(code: String, symbol: String) = SmartMoneyMidResult(symbol, code, 100L, 120.0, SmartMoneyMidMetrics(3.4, "خرید میانی", 10.0, 5.0, 1.8, 0.2, 5))
}
