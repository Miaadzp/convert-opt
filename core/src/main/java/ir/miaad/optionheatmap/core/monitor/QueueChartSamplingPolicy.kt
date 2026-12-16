package ir.miaad.optionheatmap.core.monitor

/** Minute-bucket and per-calendar-day limits for the queue chart. */
object QueueChartSamplingPolicy {
    const val MINUTE_MS = 60_000L
    const val MAX_POINTS_PER_DAY = 24 * 60

    fun minuteBucket(timestampMs: Long): Long = timestampMs / MINUTE_MS * MINUTE_MS

    fun shouldSample(lastSampleMinute: Long?, timestampMs: Long): Boolean =
        lastSampleMinute != minuteBucket(timestampMs)

    fun shouldReset(currentDateKey: String?, newDateKey: String): Boolean =
        currentDateKey != newDateKey
}
