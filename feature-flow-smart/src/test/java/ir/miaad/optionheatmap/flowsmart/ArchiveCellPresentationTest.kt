package ir.miaad.optionheatmap.flowsmart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveCellPresentationTest {
    @Test fun strongerBuyGetsLargerWidthEvenWhenEarlierSellIsOnTheLeft() {
        val cell = archiveCellPresentation(
            buyScore = 8.0,
            sellScore = 2.0,
            buyCount = 3,
            sellCount = 2,
            firstBuyAtMs = 2_000,
            firstSellAtMs = 1_000
        )

        assertFalse(cell.leftIsBuy)
        assertEquals(25.0, cell.leftWeight, 0.0)
        assertEquals(75.0, cell.rightWeight, 0.0)
    }

    @Test fun strongerSellGetsLargerWidthWhenEarlierSellIsOnTheLeft() {
        val cell = archiveCellPresentation(
            buyScore = 2.0,
            sellScore = 8.0,
            buyCount = 2,
            sellCount = 3,
            firstBuyAtMs = 2_000,
            firstSellAtMs = 1_000
        )

        assertFalse(cell.leftIsBuy)
        assertEquals(75.0, cell.leftWeight, 0.0)
        assertEquals(25.0, cell.rightWeight, 0.0)
    }

    @Test fun earlierBuyStaysOnTheLeftEvenWhenSellIsStronger() {
        val cell = archiveCellPresentation(2.0, 8.0, 2, 3, 1_000, 2_000)

        assertTrue(cell.leftIsBuy)
        assertEquals(25.0, cell.leftWeight, 0.0)
        assertEquals(75.0, cell.rightWeight, 0.0)
    }

    @Test fun splitWidthUsesTheSameTwentyFiveToSeventyFivePercentClampAsWeb() {
        val buyDominant = archiveCellPresentation(9.0, 1.0, 1, 1, 1, 2)
        val sellDominant = archiveCellPresentation(1.0, 9.0, 1, 1, 2, 1)

        assertEquals(75.0, buyDominant.leftWeight, 0.0)
        assertEquals(75.0, sellDominant.leftWeight, 0.0)
    }

    @Test fun missingTimestampsFallBackToStrongerSignalForLeftSide() {
        val cell = archiveCellPresentation(4.0, 6.0, 2, 2, null, null)
        assertFalse(cell.leftIsBuy)
        assertEquals(60.0, cell.leftWeight, 0.0)
        assertEquals(40.0, cell.rightWeight, 0.0)
    }

    @Test fun intensityMatchesWebV29SixtyFortyFormula() {
        assertEquals(0.7, archiveSignalIntensity(10.0, 1), 0.000001)
        assertEquals(0.4, archiveSignalIntensity(0.0, 4), 0.000001)
        assertEquals(1.0, archiveSignalIntensity(10.0, 4), 0.000001)
        assertEquals(0.1, archiveSignalIntensity(0.0, 1), 0.000001)
    }
}
