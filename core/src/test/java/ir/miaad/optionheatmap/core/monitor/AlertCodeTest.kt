package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.alerts.AlertCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertCodeTest {

    @Test
    fun catalogContainsExactlyTheSevenRequestedCodes() {
        assertEquals(
            listOf("Q1", "Q3", "Q5", "S2", "S4", "S5", "V5"),
            AlertCatalog.definitions.map { it.code.value }
        )
    }

    @Test
    fun buyQueueDropCodesDistinguishFastDropFromOneMinutePeakDrop() {
        val monitor = SymbolMonitor(
            "TEST",
            AlertConfig(dropShortPct = 10.0, dropPeakPct = 20.0, cooldownMs = 0)
        )
        monitor.process(input(0L, QueueSide.BUY, 1_000.0))
        val alert = monitor.process(input(10_000L, QueueSide.BUY, 800.0)).alerts.single()
        assertEquals(AlertCode.Q1, alert.code)

        val peakMonitor = SymbolMonitor(
            "TEST",
            AlertConfig(dropShortPct = 50.0, dropPeakPct = 20.0, cooldownMs = 0)
        )
        peakMonitor.process(input(0L, QueueSide.BUY, 1_000.0))
        peakMonitor.process(input(10_000L, QueueSide.BUY, 900.0))
        val peakAlert = peakMonitor.process(input(20_000L, QueueSide.BUY, 700.0)).alerts.single()
        assertEquals(AlertCode.Q3, peakAlert.code)
    }

    @Test
    fun sellQueueDropCodesDistinguishFastDropFromOneMinutePeakDrop() {
        val monitor = SymbolMonitor(
            "TEST",
            AlertConfig(dropShortPct = 10.0, dropPeakPct = 20.0, cooldownMs = 0)
        )
        monitor.process(input(0L, QueueSide.SELL, 1_000.0))
        val alert = monitor.process(input(10_000L, QueueSide.SELL, 800.0)).alerts.single()
        assertEquals(AlertCode.S2, alert.code)

        val peakMonitor = SymbolMonitor(
            "TEST",
            AlertConfig(dropShortPct = 50.0, dropPeakPct = 20.0, cooldownMs = 0)
        )
        peakMonitor.process(input(0L, QueueSide.SELL, 1_000.0))
        peakMonitor.process(input(10_000L, QueueSide.SELL, 900.0))
        val peakAlert = peakMonitor.process(input(20_000L, QueueSide.SELL, 700.0)).alerts.single()
        assertEquals(AlertCode.S4, peakAlert.code)
    }

    @Test
    fun queueCompletionCodesDependOnPreviousQueueSide() {
        val buyMonitor = SymbolMonitor("TEST", AlertConfig(cooldownMs = 0))
        buyMonitor.process(input(0L, QueueSide.BUY, 1_000.0))
        assertEquals(AlertCode.Q5, buyMonitor.process(input(10_000L, QueueSide.NONE, 0.0)).alerts.single().code)

        val sellMonitor = SymbolMonitor("TEST", AlertConfig(cooldownMs = 0))
        sellMonitor.process(input(0L, QueueSide.SELL, 1_000.0))
        assertEquals(AlertCode.S5, sellMonitor.process(input(10_000L, QueueSide.NONE, 0.0)).alerts.single().code)
    }

    @Test
    fun volumeSpikeUsesV5() {
        val monitor = SymbolMonitor(
            "TEST",
            AlertConfig(dropShortPct = 100.0, dropPeakPct = 100.0, volumeMultiple = 3.0, cooldownMs = 0)
        )
        monitor.process(input(0L, QueueSide.NONE, 0.0, 1_000.0))
        monitor.process(input(30_000L, QueueSide.NONE, 0.0, 1_300.0))
        monitor.process(input(60_000L, QueueSide.NONE, 0.0, 1_600.0))
        val alerts = monitor.process(input(70_000L, QueueSide.NONE, 0.0, 2_500.0)).alerts
        assertTrue(alerts.any { it.code == AlertCode.V5 })
    }

    private fun input(
        timeMs: Long,
        side: QueueSide,
        queueVolume: Double,
        totalVolume: Double = 0.0
    ): MonitorInput {
        val best = when (side) {
            QueueSide.BUY -> BestLimit1(100.0, queueVolume, 90.0, 0.0)
            QueueSide.SELL -> BestLimit1(100.0, 0.0, 90.0, queueVolume)
            QueueSide.NONE -> BestLimit1(0.0, 0.0, 0.0, 0.0)
        }
        val lastTrade = when (side) {
            QueueSide.BUY -> 100.0
            QueueSide.SELL -> 90.0
            QueueSide.NONE -> 95.0
        }
        return MonitorInput(
            timeMs = timeMs,
            best = best,
            info = PriceInfo(lastTrade, 95.0, totalVolume),
            limits = DayLimits(100.0, 90.0),
            preOpen = false
        )
    }
}
