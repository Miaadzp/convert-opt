package ir.miaad.optionheatmap.core.archive

import ir.miaad.optionheatmap.core.data.WatchlistItem

/**
 * Builds the read model for the live "Today" timeline.
 *
 * The current enabled watchlist supplies rows before the first market observation.
 * Persisted minute blocks are merged by instrument code as they become available.
 * Older OPEN days are reconciled on every read, so a day boundary is handled even
 * when the app was not running at midnight.
 *
 * Empty Today data is intentionally not inserted into Room. The day and its rows
 * remain an in-memory read model until observations are committed by ArchiveStorage.
 */
class ArchiveTodayReader internal constructor(
    private val blockReader: ArchiveBlockReader,
    private val storage: ArchiveStorage
) {
    constructor(database: ArchiveDatabase) : this(
        blockReader = ArchiveBlockReader(database),
        storage = ArchiveStorage(database)
    )

    suspend fun readToday(watchlist: List<WatchlistItem>): ArchiveDayBlocks {
        val today = ArchiveTimePolicy.dayKeyAt(System.currentTimeMillis())

        // Reconcile dates before reading Today. This also handles a closed app crossing midnight.
        storage.reconcileDay()

        val savedDay = blockReader.readDay(today.dayKey)
        val savedSymbolsByCode = savedDay?.symbols?.associateBy { it.insCode }.orEmpty()

        // Match the live Flow page: only enabled watchlist entries are shown, in watchlist order.
        val todaySymbols = watchlist
            .asSequence()
            .filter { it.enabled }
            .distinctBy { it.insCode }
            .mapIndexed { index, item ->
                val saved = savedSymbolsByCode[item.insCode]
                ArchiveSymbolBlocks(
                    insCode = item.insCode,
                    symbol = item.symbol,
                    fullName = item.fullName.takeIf { it.isNotBlank() },
                    orderIndex = index,
                    minutes = saved?.minutes.orEmpty()
                )
            }
            .toList()

        return ArchiveDayBlocks(
            dayKey = today.dayKey,
            gregorianEpochDay = today.gregorianEpochDay,
            state = savedDay?.state ?: "OPEN",
            blockFormatVersion = savedDay?.blockFormatVersion ?: 1,
            symbols = todaySymbols
        )
    }
}
