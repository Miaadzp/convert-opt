package ir.miaad.optionheatmap.flowsmart

import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.FlowEngineResult
import ir.miaad.optionheatmap.core.monitor.FlowMidResult
import ir.miaad.optionheatmap.core.monitor.SmartMoneyEngineResult
import ir.miaad.optionheatmap.core.monitor.SmartMoneyMidResult

enum class OrderFlowViewMode {
    SHORT, SHORT_AND_MID;
    fun toggled(): OrderFlowViewMode = if (this == SHORT) SHORT_AND_MID else SHORT
    val showsMidColumns: Boolean get() = this == SHORT_AND_MID
}

enum class OrderFlowRowType { FLOW_MID, FLOW_SHORT, SMART_MONEY_SHORT, SMART_MONEY_MID }
enum class SignalTone { POSITIVE, NEGATIVE, NEUTRAL }

data class FlowTableRow(
    val symbol: String,
    val insCode: String,
    val type: OrderFlowRowType,
    val flowShortResult: FlowEngineResult? = null,
    val flowMidResult: FlowMidResult? = null,
    val smartMoneyShortResult: SmartMoneyEngineResult? = null,
    val smartMoneyMidResult: SmartMoneyMidResult? = null
)

fun projectFlowTableRows(
    watchlist: List<WatchlistItem>,
    viewMode: OrderFlowViewMode,
    flowShortResults: Map<String, FlowEngineResult>,
    flowMidResults: Map<String, FlowMidResult>,
    smartMoneyShortResults: Map<String, SmartMoneyEngineResult>,
    smartMoneyMidResults: Map<String, SmartMoneyMidResult>
): List<FlowTableRow> = buildList {
    watchlist.filter { it.enabled }.forEach { item ->
        fun <T> matching(results: Map<String, T>, insCodeOf: (T) -> String): T? =
            results[item.insCode]?.takeIf { insCodeOf(it) == item.insCode }
        val flowShort = matching(flowShortResults) { it.insCode }
        val flowMid = matching(flowMidResults) { it.insCode }
        val smartShort = matching(smartMoneyShortResults) { it.insCode }
        val smartMid = matching(smartMoneyMidResults) { it.insCode }

        if (viewMode == OrderFlowViewMode.SHORT_AND_MID) {
            add(FlowTableRow(item.symbol, item.insCode, OrderFlowRowType.FLOW_MID, flowMidResult = flowMid))
        }
        add(FlowTableRow(item.symbol, item.insCode, OrderFlowRowType.FLOW_SHORT, flowShortResult = flowShort))
        add(FlowTableRow(item.symbol, item.insCode, OrderFlowRowType.SMART_MONEY_SHORT, smartMoneyShortResult = smartShort))
        if (viewMode == OrderFlowViewMode.SHORT_AND_MID) {
            add(FlowTableRow(item.symbol, item.insCode, OrderFlowRowType.SMART_MONEY_MID, smartMoneyMidResult = smartMid))
        }
    }
}

fun midSignalTone(score: Double?): SignalTone = when {
    score == null || !score.isFinite() -> SignalTone.NEUTRAL
    score >= 3.0 -> SignalTone.POSITIVE
    score <= -3.0 -> SignalTone.NEGATIVE
    else -> SignalTone.NEUTRAL
}

fun shortSignalTone(type: OrderFlowRowType, score: Double?): SignalTone {
    val threshold = when (type) {
        OrderFlowRowType.FLOW_SHORT -> 2.2
        OrderFlowRowType.SMART_MONEY_SHORT -> 2.0
        else -> return SignalTone.NEUTRAL
    }
    return when {
        score == null || !score.isFinite() -> SignalTone.NEUTRAL
        score >= threshold -> SignalTone.POSITIVE
        score <= -threshold -> SignalTone.NEGATIVE
        else -> SignalTone.NEUTRAL
    }
}


data class FlowTableCellTones(
    val shortScore: SignalTone,
    val shortSignal: SignalTone,
    val midScore: SignalTone,
    val midSignal: SignalTone
)

/** Each visible cell is colored only by its own timeframe's result and displayed value. */
fun flowTableCellTones(row: FlowTableRow): FlowTableCellTones {
    val shortScore = when (row.type) {
        OrderFlowRowType.FLOW_SHORT -> row.flowShortResult?.metrics?.score
        OrderFlowRowType.SMART_MONEY_SHORT -> row.smartMoneyShortResult?.metrics?.score
        else -> null
    }
    val shortBias = when (row.type) {
        OrderFlowRowType.FLOW_SHORT -> row.flowShortResult?.metrics?.bias
        OrderFlowRowType.SMART_MONEY_SHORT -> row.smartMoneyShortResult?.metrics?.bias
        else -> null
    }
    val midScore = when (row.type) {
        OrderFlowRowType.FLOW_MID -> row.flowMidResult?.metrics?.score
        OrderFlowRowType.SMART_MONEY_MID -> row.smartMoneyMidResult?.metrics?.score
        else -> null
    }
    val midBias = when (row.type) {
        OrderFlowRowType.FLOW_MID -> row.flowMidResult?.metrics?.bias
        OrderFlowRowType.SMART_MONEY_MID -> row.smartMoneyMidResult?.metrics?.bias
        else -> null
    }
    val shortTone = shortSignalTone(row.type, shortScore)
    val midTone = midSignalTone(midScore)
    fun hasDisplayValue(value: String?): Boolean = !value.isNullOrBlank() && value != "—"
    return FlowTableCellTones(
        shortScore = if (shortScore?.isFinite() == true) shortTone else SignalTone.NEUTRAL,
        shortSignal = if (shortScore?.isFinite() == true && hasDisplayValue(shortBias)) shortTone else SignalTone.NEUTRAL,
        midScore = if (midScore?.isFinite() == true) midTone else SignalTone.NEUTRAL,
        midSignal = if (midScore?.isFinite() == true && hasDisplayValue(midBias)) midTone else SignalTone.NEUTRAL
    )
}


enum class SmartMoneyViewMode { SHORT, MID }

data class SmartMoneyTableRow(
    val symbol: String,
    val insCode: String,
    val shortResult: SmartMoneyEngineResult? = null,
    val midResult: SmartMoneyMidResult? = null
)

/** Projects only enabled watchlist symbols, preserving their configured order. */
fun projectSmartMoneyTableRows(
    watchlist: List<WatchlistItem>,
    viewMode: SmartMoneyViewMode,
    shortResults: Map<String, SmartMoneyEngineResult>,
    midResults: Map<String, SmartMoneyMidResult>
): List<SmartMoneyTableRow> = watchlist.asSequence()
    .filter { it.enabled }
    .map { item ->
        val short = shortResults[item.insCode]?.takeIf { it.insCode == item.insCode }
        val mid = midResults[item.insCode]?.takeIf { it.insCode == item.insCode }
        SmartMoneyTableRow(
            symbol = item.symbol,
            insCode = item.insCode,
            shortResult = if (viewMode == SmartMoneyViewMode.SHORT) short else null,
            midResult = if (viewMode == SmartMoneyViewMode.MID) mid else null
        )
    }
    .toList()
