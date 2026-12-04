package ir.miaad.optionheatmap.core.archive

/** A date available in the archive selector, newest first. */
data class ArchiveDateOption(
    val dayKey: String,
    val gregorianEpochDay: Long
)

/**
 * Read boundary for the historical Archive page.
 *
 * The archive selector contains only dates with committed minute data that have
 * crossed the day boundary. Symbol identity and ordering come from that archived
 * day, not from the current watchlist.
 */
class ArchiveHistoryReader internal constructor(
    private val dao: ArchiveDao,
    private val storage: ArchiveStorage,
    private val blockReader: ArchiveBlockReader
) {
    constructor(database: ArchiveDatabase) : this(
        dao = database.archiveDao(),
        storage = ArchiveStorage(database),
        blockReader = ArchiveBlockReader(database)
    )

    /**
     * Reconciles missed day boundaries, then returns archived dates with data.
     * The storage retention policy is authoritative; this read path never expands it.
     */
    suspend fun listArchiveDates(): List<ArchiveDateOption> {
        storage.reconcileDay()
        return dao.getArchivedDaysWithData()
            .take(ArchiveRetentionPolicy.MAX_DAYS_WITH_DATA)
            .map { day ->
                ArchiveDateOption(
                    dayKey = day.dayKey,
                    gregorianEpochDay = day.gregorianEpochDay
                )
            }
    }

    /**
     * Returns the selected archived day's four engine block streams.
     * Returns null for a missing date or a day that is still OPEN.
     */
    suspend fun readArchiveDay(dayKey: String): ArchiveDayBlocks? {
        require(dayKey.isNotBlank()) { "dayKey must not be blank" }
        storage.reconcileDay()
        val day = blockReader.readDay(dayKey) ?: return null
        return day.takeIf { it.state == "ARCHIVED" }
    }
}
