package ir.miaad.optionheatmap.core.archive

/** Read-only value for one engine's contribution to a saved minute block. */
data class ArchiveEngineMinuteData(
    val buyMaxScore: Double,
    val sellMaxAbsScore: Double,
    val buyCount: Long,
    val sellCount: Long,
    val firstBuyAtMs: Long?,
    val firstSellAtMs: Long?,
    val averagePrice: Double?,
    val firstPrice: Double?,
    val firstPriceAtMs: Long?,
    val lastPrice: Double?,
    val lastPriceAtMs: Long?,
    val minPrice: Double?,
    val maxPrice: Double?
)

/**
 * One symbol/minute position. The four engine rows remain independent;
 * a missing engine value means that engine produced no saved observation in this minute.
 */
data class ArchiveMinuteBlock(
    val minuteIndex: Int,
    val flowShort: ArchiveEngineMinuteData?,
    val flowMid: ArchiveEngineMinuteData?,
    val smartMoneyShort: ArchiveEngineMinuteData?,
    val smartMoneyMid: ArchiveEngineMinuteData?
) {
    init {
        require(minuteIndex in 0 until ArchiveTimePolicy.MINUTE_COUNT)
    }
}

/** Sparse saved minute cells for one symbol, ordered by minuteIndex. */
data class ArchiveSymbolBlocks(
    val insCode: String,
    val symbol: String,
    val fullName: String?,
    val orderIndex: Int?,
    val minutes: List<ArchiveMinuteBlock>
)

/** Read model for one day; symbols retain that day's saved identity and ordering. */
data class ArchiveDayBlocks(
    val dayKey: String,
    val gregorianEpochDay: Long,
    val state: String,
    val blockFormatVersion: Int,
    val symbols: List<ArchiveSymbolBlocks>
)
