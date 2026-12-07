package ir.miaad.optionheatmap.core.alerts

import ir.miaad.optionheatmap.core.monitor.Alert
import ir.miaad.optionheatmap.core.monitor.AlertCode
import ir.miaad.optionheatmap.core.monitor.AlertKind
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertStableIdCompatibilityTest {

    @Test
    fun stableIdMatchesTheLegacyFiveFieldFormula() {
        val alert = Alert(
            timeMs = 1_700_000_000_000L,
            symbol = "IRO1",
            kind = AlertKind.VOLUME_SPIKE,
            text = "sample alert",
            code = AlertCode.V5
        )

        assertEquals(
            "921d6f6a5052e79451882c8fd31262241cb71dcc9ab20ff619901c80e049bb5b",
            AlertCenter.stableId(alert)
        )
    }

    @Test
    fun legacyHistoryWithoutCodeStillGetsACompatibleCode() {
        assertEquals(
            AlertCode.V5,
            AlertCatalog.legacyCode(AlertKind.VOLUME_SPIKE, "old volume alert")
        )
        assertEquals(
            AlertCode.Q3,
            AlertCatalog.legacyCode(AlertKind.QUEUE_BUY_DROP, "صف از اوج کاهش یافت")
        )
    }
}
