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
    fun queueVolumeUsesPositiveBuyAndNegativeSellDirection() {
        assertEquals(120.0, QueueChartSamplingPolicy.signedQueueVolume(QueueSide.BUY, 120.0), 0.0)
        assertEquals(-80.0, QueueChartSamplingPolicy.signedQueueVolume(QueueSide.SELL, 80.0), 0.0)
        assertEquals(0.0, QueueChartSamplingPolicy.signedQueueVolume(QueueSide.NONE, 80.0), 0.0)
    }

    @Test
    fun persistenceOccursOnlyOncePerSymbolMinuteAndOnlyForCurrentObservations() {
        assertTrue(QueueChartSamplingPolicy.shouldPersistObservation(null, 60_000L, 60_001L))
        assertFalse(QueueChartSamplingPolicy.shouldPersistObservation(60_000L, 60_002L, 60_003L))
        assertFalse(QueueChartSamplingPolicy.shouldPersistObservation(null, 59_999L, 60_001L))
        assertTrue(QueueChartSamplingPolicy.shouldPersistObservation(60_000L, 120_000L, 120_001L))
    }

    @Test
    fun liveUpdatesReplaceTheCurrentMinutePoint() {
        val points = mutableListOf(0L to 1.0)

        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 60_001L, 2.0)
        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 70_000L, 3.0)

        assertEquals(listOf(0L to 1.0, 60_000L to 3.0), points)
    }

    @Test
    fun liveUpdatesAppendOnlyWhenTheMinuteChanges() {
        val points = mutableListOf<Pair<Long, Double>>()

        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 119_999L, 2.0)
        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 120_000L, 3.0)

        assertEquals(listOf(60_000L to 2.0, 120_000L to 3.0), points)
    }

    @Test
    fun persistenceRejectsAnObservationFromThePreviousMinute() {
        assertFalse(
            QueueChartSamplingPolicy.isObservationFromCurrentMinute(59_999L, 60_001L)
        )
        assertTrue(
            QueueChartSamplingPolicy.isObservationFromCurrentMinute(60_000L, 60_001L)
        )
        assertFalse(
            QueueChartSamplingPolicy.isObservationFromCurrentMinute(60_002L, 60_001L)
        )
    }

    @Test
    fun outOfOrderUpdatesKeepPointsSortedAndUnique() {
        val points = mutableListOf(0L to 1.0, 120_000L to 3.0)

        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 60_001L, 2.0)
        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 60_500L, 2.5)

        assertEquals(
            listOf(0L to 1.0, 60_000L to 2.5, 120_000L to 3.0),
            points
        )
    }

    @Test
    fun updateRemovesExistingDuplicateMinuteBuckets() {
        val points = mutableListOf(
            0L to 1.0,
            60_000L to 2.0,
            60_500L to 2.2,
            120_000L to 3.0
        )

        QueueChartSamplingPolicy.updateLatestMinutePoint(points, 60_900L, 2.9)

        assertEquals(
            listOf(0L to 1.0, 60_000L to 2.9, 120_000L to 3.0),
            points
        )
    }

    @Test
    fun liveUpdatesKeepTheDailyPointCapacity() {
        val points = MutableList(QueueChartSamplingPolicy.MAX_POINTS_PER_DAY) { index ->
            index * QueueChartSamplingPolicy.MINUTE_MS to index.toDouble()
        }

        QueueChartSamplingPolicy.updateLatestMinutePoint(
            points,
            QueueChartSamplingPolicy.MAX_POINTS_PER_DAY * QueueChartSamplingPolicy.MINUTE_MS,
            9.0
        )

        assertEquals(QueueChartSamplingPolicy.MAX_POINTS_PER_DAY, points.size)
        assertEquals(QueueChartSamplingPolicy.MINUTE_MS, points.first().first)
        assertEquals(
            QueueChartSamplingPolicy.MAX_POINTS_PER_DAY * QueueChartSamplingPolicy.MINUTE_MS,
            points.last().first
        )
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
