package ir.miaad.optionheatmap.core.archive

import ir.miaad.optionheatmap.core.calendar.JalaliDate

/** The four independently stored output streams defined by the product requirements. */
enum class ArchiveEngineType {
    FLOW_SHORT,
    FLOW_MID,
    SMART_MONEY_SHORT,
    SMART_MONEY_MID
}

/**
 * Stable day identity.
 *
 * The Jalali key is the user-facing/archive identity; the Gregorian epoch day is
 * retained for unambiguous chronological ordering.
 */
data class ArchiveDayKey internal constructor(
    val jalaliDate: JalaliDate,
    val gregorianEpochDay: Long
) {
    val dayKey: String
        get() = jalaliDate.key()
}

/** Immutable symbol metadata captured for one archive day, independent of today's watchlist. */
data class ArchiveSymbolSnapshot(
    val day: ArchiveDayKey,
    val insCode: String,
    val symbol: String,
    val fullName: String? = null,
    val orderIndex: Int? = null
) {
    init {
        require(insCode.isNotBlank()) { "insCode must not be blank" }
        require(symbol.isNotBlank()) { "symbol must not be blank" }
        require(orderIndex == null || orderIndex >= 0) { "orderIndex cannot be negative" }
    }
}

/** Address of one engine's one-minute archive cell. */
data class ArchiveMinuteKey(
    val day: ArchiveDayKey,
    val insCode: String,
    val engineType: ArchiveEngineType,
    val minuteIndex: Int
) {
    init {
        require(insCode.isNotBlank()) { "insCode must not be blank" }
        require(minuteIndex in 0 until ArchiveTimePolicy.MINUTE_COUNT) {
            "minuteIndex must be in 0 until ${ArchiveTimePolicy.MINUTE_COUNT}"
        }
    }
}

/** A timestamp mapped to its Jalali day and, when inside the session, its minute cell. */
data class ArchiveMinutePosition(
    val day: ArchiveDayKey,
    val minuteIndex: Int
) {
    init {
        require(minuteIndex in 0 until ArchiveTimePolicy.MINUTE_COUNT) {
            "minuteIndex must be in 0 until ${ArchiveTimePolicy.MINUTE_COUNT}"
        }
    }
}
