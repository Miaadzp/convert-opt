package ir.miaad.optionheatmap.core.archive

import androidx.room.withTransaction

/**
 * Read path for the timeline/archive model.
 *
 * It returns only minute positions that contain saved data. The UI can render the
 * complete 225-minute timeline and treat absent positions as empty without allocating
 * 225 database objects per symbol.
 */
class ArchiveBlockReader(private val database: ArchiveDatabase) {
    private val dao = database.archiveDao()

    suspend fun readDay(dayKey: String): ArchiveDayBlocks? {
        require(dayKey.isNotBlank()) { "dayKey must not be blank" }

        return database.withTransaction {
            val day = dao.getDay(dayKey) ?: return@withTransaction null
            val symbols = dao.getSymbolsForDay(dayKey)
            val rowsBySymbol = dao.getEngineMinutesForDay(dayKey).groupBy { it.insCode }

            val symbolBlocks = symbols.map { symbol ->
                val minutes = rowsBySymbol[symbol.insCode]
                    .orEmpty()
                    .groupBy { it.minuteIndex }
                    .toSortedMap()
                    .map { (minuteIndex, engineRows) ->
                        val byEngine = engineRows.associateBy {
                            ArchiveEngineType.valueOf(it.engineType)
                        }
                        ArchiveMinuteBlock(
                            minuteIndex = minuteIndex,
                            flowShort = byEngine[ArchiveEngineType.FLOW_SHORT]?.toReadData(),
                            flowMid = byEngine[ArchiveEngineType.FLOW_MID]?.toReadData(),
                            smartMoneyShort = byEngine[ArchiveEngineType.SMART_MONEY_SHORT]?.toReadData(),
                            smartMoneyMid = byEngine[ArchiveEngineType.SMART_MONEY_MID]?.toReadData()
                        )
                    }

                ArchiveSymbolBlocks(
                    insCode = symbol.insCode,
                    symbol = symbol.symbol,
                    fullName = symbol.fullName,
                    orderIndex = symbol.orderIndex,
                    minutes = minutes
                )
            }

            ArchiveDayBlocks(
                dayKey = day.dayKey,
                gregorianEpochDay = day.gregorianEpochDay,
                state = day.state,
                blockFormatVersion = day.blockFormatVersion,
                symbols = symbolBlocks
            )
        }
    }

    private fun ArchiveEngineMinuteEntity.toReadData() = ArchiveEngineMinuteData(
        buyMaxScore = buyMaxScore,
        sellMaxAbsScore = sellMaxAbsScore,
        buyCount = buyCount,
        sellCount = sellCount,
        firstBuyAtMs = firstBuyAtMs,
        firstSellAtMs = firstSellAtMs,
        averagePrice = if (priceCount > 0) priceSum / priceCount else null,
        firstPrice = firstPrice,
        firstPriceAtMs = firstPriceAtMs,
        lastPrice = lastPrice,
        lastPriceAtMs = lastPriceAtMs,
        minPrice = minPrice,
        maxPrice = maxPrice
    )
}
