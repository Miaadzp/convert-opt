package ir.miaad.optionheatmap.flowsmart

import ir.miaad.optionheatmap.core.archive.ArchiveEngineType
import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveTimelineModeTest {
    @Test
    fun shortModeShowsOnlyTheTwoShortRows() {
        assertEquals(
            listOf(
                ArchiveEngineType.FLOW_SHORT,
                ArchiveEngineType.SMART_MONEY_SHORT
            ),
            visibleArchiveEngineTypes(OrderFlowViewMode.SHORT)
        )
    }

    @Test
    fun combinedModeShowsFourRowsInProductOrder() {
        assertEquals(
            listOf(
                ArchiveEngineType.FLOW_MID,
                ArchiveEngineType.FLOW_SHORT,
                ArchiveEngineType.SMART_MONEY_SHORT,
                ArchiveEngineType.SMART_MONEY_MID
            ),
            visibleArchiveEngineTypes(OrderFlowViewMode.SHORT_AND_MID)
        )
    }
}
