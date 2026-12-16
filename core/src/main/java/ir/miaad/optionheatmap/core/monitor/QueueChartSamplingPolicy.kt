package ir.miaad.optionheatmap.core.monitor

/** Minute-bucket, per-symbol persistence, and per-calendar-day limits for the queue chart. */
object QueueChartSamplingPolicy {
    const val MINUTE_MS = 60_000L
    const val MAX_POINTS_PER_DAY = 24 * 60

    fun minuteBucket(timestampMs: Long): Long = timestampMs / MINUTE_MS * MINUTE_MS

    fun shouldSample(lastSampleMinute: Long?, timestampMs: Long): Boolean =
        lastSampleMinute != minuteBucket(timestampMs)

    /** True only when the successful observation belongs to the minute being persisted. */
    fun isObservationFromCurrentMinute(observationTimestampMs: Long, nowMs: Long): Boolean =
        observationTimestampMs <= nowMs &&
            minuteBucket(observationTimestampMs) == minuteBucket(nowMs)

    /** True when a completed observation can be persisted once in its Tehran-local minute. */
    fun shouldPersistObservation(
        lastPersistedMinute: Long?,
        observationTimestampMs: Long,
        nowMs: Long
    ): Boolean =
        isObservationFromCurrentMinute(observationTimestampMs, nowMs) &&
            lastPersistedMinute != minuteBucket(nowMs)

    /**
     * Keeps one point per minute in chronological order, replacing an existing bucket
     * even when it is not currently the last point.
     */
    fun updateLatestMinutePoint(
        points: MutableList<Pair<Long, Double>>,
        timestampMs: Long,
        queueVolume: Double
    ) {
        val minute = minuteBucket(timestampMs)
        val normalized = points
            .groupBy { minuteBucket(it.first) }
            .map { (bucket, entries) -> bucket to entries.last().second }
            .toMutableList()

        val existingIndex = normalized.indexOfFirst { it.first == minute }
        if (existingIndex >= 0) {
            normalized[existingIndex] = minute to queueVolume
        } else {
            normalized.add(minute to queueVolume)
        }

        normalized.sortBy { it.first }
        val retained = normalized.takeLast(MAX_POINTS_PER_DAY)
        points.clear()
        points.addAll(retained)
    }

    fun shouldReset(currentDateKey: String?, newDateKey: String): Boolean =
        currentDateKey != newDateKey
}
