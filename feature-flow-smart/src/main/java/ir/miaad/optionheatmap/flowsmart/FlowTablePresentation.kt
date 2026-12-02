package ir.miaad.optionheatmap.flowsmart

import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.FlowEngineResult
import ir.miaad.optionheatmap.core.monitor.FlowMidResult

enum class OrderFlowViewMode {
    SHORT,
    SHORT_AND_MID;

    fun toggled(): OrderFlowViewMode =
        if (this == SHORT) SHORT_AND_MID else SHORT

    val showsMidColumns: Boolean
        get() = this == SHORT_AND_MID
}

enum class MidSignalTone {
    POSITIVE,
    NEGATIVE,
    NEUTRAL
}

data class FlowTableRow(
    val symbol: String,
    val insCode: String,
    val shortResult: FlowEngineResult?,
    val midResult: FlowMidResult?
)

fun projectFlowTableRows(
    watchlist: List<WatchlistItem>,
    shortResults: Map<String, FlowEngineResult>,
    midResults: Map<String, FlowMidResult>
): List<FlowTableRow> =
    watchlist.asSequence()
        .filter { it.enabled }
        .map { item ->
            FlowTableRow(
                symbol = item.symbol,
                insCode = item.insCode,
                shortResult = shortResults[item.insCode],
                midResult = midResults[item.insCode]
            )
        }
        .toList()

fun midSignalTone(score: Double?): MidSignalTone = when {
    score == null || !score.isFinite() -> MidSignalTone.NEUTRAL
    score >= 3.0 -> MidSignalTone.POSITIVE
    score <= -3.0 -> MidSignalTone.NEGATIVE
    else -> MidSignalTone.NEUTRAL
}
