package ir.miaad.optionheatmap.core.archive

import ir.miaad.optionheatmap.core.data.WatchlistItem

/**
 * Single read boundary for Today and Archive.
 *
 * All readers share one ArchiveDatabase-backed storage and block reader so day
 * reconciliation and block mapping follow the same persistence boundary.
 * This class exposes data only; it does not own UI state or engine execution.
 */
class ArchiveReadRepository(database: ArchiveDatabase) {
    private val storage = ArchiveStorage(database)
    private val blockReader = ArchiveBlockReader(database)
    private val todayReader = ArchiveTodayReader(blockReader, storage)
    private val historyReader = ArchiveHistoryReader(
        dao = database.archiveDao(),
        storage = storage,
        blockReader = blockReader
    )

    suspend fun readToday(watchlist: List<WatchlistItem>): ArchiveDayBlocks =
        todayReader.readToday(watchlist)

    suspend fun listArchiveDates(): List<ArchiveDateOption> =
        historyReader.listArchiveDates()

    suspend fun readArchiveDay(dayKey: String): ArchiveDayBlocks? =
        historyReader.readArchiveDay(dayKey)
}
