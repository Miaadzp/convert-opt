package ir.miaad.optionheatmap.core.archive

/**
 * Pure retention policy for days that already contain archive data.
 *
 * Callers pass only days with committed archive data. Empty calendar days are never counted.
 * The storage layer includes Today in this set whenever Today has data; this policy does
 * not exclude the current date or apply a separate holiday/calendar-day count.
 */
object ArchiveRetentionPolicy {
    const val MAX_DAYS_WITH_DATA = 20

    /** Newest retained days first. */
    fun retainedDays(daysWithData: Collection<ArchiveDayKey>): List<ArchiveDayKey> =
        orderedDistinct(daysWithData).take(MAX_DAYS_WITH_DATA)

    /** Oldest days beyond the retention limit, in deletion order. */
    fun expiredDays(daysWithData: Collection<ArchiveDayKey>): List<ArchiveDayKey> =
        orderedDistinct(daysWithData).drop(MAX_DAYS_WITH_DATA)

    private fun orderedDistinct(days: Collection<ArchiveDayKey>): List<ArchiveDayKey> =
        days.distinctBy { it.dayKey }
            .sortedWith(
                compareByDescending<ArchiveDayKey> { it.gregorianEpochDay }
                    .thenByDescending { it.dayKey }
            )
}
