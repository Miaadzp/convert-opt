package ir.miaad.optionheatmap.core.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueChartSamplingPolicyTest {
    @Test
    fun minuteBucketRoundsDownToMinuteBoundary() {
        assertEquals(120_000L, QueueChartSamplingPolicy.minuteBucket(179_999L))
    }

    @Test
    fun samplingOccursOncePerMinute() {
        assertTrue(QueueChartSamplingPolicy.shouldSample(null, 60_001L))
        assertFalse(QueueChartSamplingPolicy.shouldSample(60_000L, 119_999L))
        assertTrue(QueueChartSamplingPolicy.shouldSample(60_000L, 120_000L))
    }

    @Test
    fun chartCapacityCoversOneCalendarDayAtOnePointPerMinute() {
        assertEquals(1_440, QueueChartSamplingPolicy.MAX_POINTS_PER_DAY)
    }

    @Test
    fun chartResetsOnlyWhenTehranDateKeyChanges() {
        assertFalse(QueueChartSamplingPolicy.shouldReset("1405/01/02", "1405/01/02"))
        assertTrue(QueueChartSamplingPolicy.shouldReset("1405/01/02", "1405/01/03"))
    }
}
