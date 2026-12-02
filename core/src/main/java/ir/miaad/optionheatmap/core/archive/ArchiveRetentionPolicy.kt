package ir.miaad.optionheatmap.core.archive

/**
 * Pure retention policy for days that already contain archive data.
 *
 * Callers pass only days with data. Empty calendar days are therefore never counted.
 * Whether the current day belongs in that candidate set remains a storage/lifecycle
 * decision and is deliberately not inferred here.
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
