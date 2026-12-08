package ir.miaad.optionheatmap.core.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BestLimits5MergeTest {
    private fun level(number: Int, bidPrice: Double) = OrderBookLevel(
        number = number,
        bidPrice = bidPrice,
        bidQty = 10.0,
        bidOrderCount = 1.0,
        askPrice = bidPrice + 1.0,
        askQty = 20.0,
        askOrderCount = 2.0
    )

    @Test
    fun partialResponseReplacesPresentLevelAndPreservesMissingLevels() {
        val previous = BestLimits5((1..5).map { level(it, it * 100.0) })
        val incoming = BestLimits5(listOf(level(1, 999.0), null, null, null, null))

        val merged = mergeBestLimits5(previous, incoming)!!

        assertEquals(999.0, merged.level(1)!!.bidPrice, 0.0)
        (2..5).forEach { number ->
            assertEquals(number * 100.0, merged.level(number)!!.bidPrice, 0.0)
        }
    }

    @Test
    fun sparseResponseUpdatesItsExplicitLevelWithoutShiftingOtherLevels() {
        val previous = BestLimits5((1..5).map { level(it, it * 100.0) })
        val incoming = BestLimits5(listOf(level(1, 999.0), null, null, null, level(5, 555.0)))

        val merged = mergeBestLimits5(previous, incoming)!!

        assertEquals(999.0, merged.level(1)!!.bidPrice, 0.0)
        assertEquals(555.0, merged.level(5)!!.bidPrice, 0.0)
        (2..4).forEach { number ->
            assertEquals(number * 100.0, merged.level(number)!!.bidPrice, 0.0)
        }
    }

    @Test
    fun absentIncomingSnapshotKeepsPreviousSnapshot() {
        val previous = BestLimits5((1..5).map { level(it, it * 100.0) })

        val merged = mergeBestLimits5(previous, null)

        assertEquals(previous, merged)
        assertNull(mergeBestLimits5(null, null))
    }

    @Test
    fun firstPartialSnapshotKeepsOnlyLevelsActuallyReceived() {
        val incoming = BestLimits5(listOf(level(1, 999.0), null, null, null, null))

        val merged = mergeBestLimits5(null, incoming)!!

        assertEquals(999.0, merged.level(1)!!.bidPrice, 0.0)
        (2..5).forEach { number -> assertNull(merged.level(number)) }
    }
}
