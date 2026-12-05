package ir.miaad.optionheatmap.core.archive

import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository

/**
 * Converts timestamps to archive day/minute coordinates.
 *
 * Session minutes are [08:45, 13:01) in Asia/Tehran, including the 13:00 minute.
 * Seconds do not create additional cells: every timestamp within a wall-clock minute maps to that minute.
 * This policy maps time only; it does not decide whether a date is a trading day.
 */
object ArchiveTimePolicy {
    const val MARKET_START_MINUTE = 8 * 60 + 45
    const val MARKET_END_MINUTE_EXCLUSIVE = 13 * 60 + 1
    const val MINUTE_COUNT = MARKET_END_MINUTE_EXCLUSIVE - MARKET_START_MINUTE

    fun dayKeyAt(timestampMs: Long): ArchiveDayKey {
        val local = WorkCalendarRepository.tehranDateTimeAt(timestampMs)
        return ArchiveDayKey(
            jalaliDate = WorkCalendarRepository.jalaliDateAt(timestampMs),
            gregorianEpochDay = local.toLocalDate().toEpochDay()
        )
    }

    /** Returns null outside [08:45, 13:01); otherwise returns an index from 0 to 255. */
    fun minuteIndexAt(timestampMs: Long): Int? {
        val local = WorkCalendarRepository.tehranDateTimeAt(timestampMs)
        return minuteIndexAtLocalMinute(local.hour * 60 + local.minute)
    }

    /** Returns null outside the configured session. */
    fun positionAt(timestampMs: Long): ArchiveMinutePosition? {
        val local = WorkCalendarRepository.tehranDateTimeAt(timestampMs)
        val minuteIndex = minuteIndexAtLocalMinute(local.hour * 60 + local.minute) ?: return null
        return ArchiveMinutePosition(
            day = ArchiveDayKey(
                jalaliDate = WorkCalendarRepository.jalaliDateAt(timestampMs),
                gregorianEpochDay = local.toLocalDate().toEpochDay()
            ),
            minuteIndex = minuteIndex
        )
    }

    private fun minuteIndexAtLocalMinute(minuteOfDay: Int): Int? {
        if (minuteOfDay !in MARKET_START_MINUTE until MARKET_END_MINUTE_EXCLUSIVE) return null
        return minuteOfDay - MARKET_START_MINUTE
    }
}
