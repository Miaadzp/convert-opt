package ir.miaad.optionheatmap.flowsmart

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.FlowEngineResult
import ir.miaad.optionheatmap.core.monitor.FlowMidResult
import ir.miaad.optionheatmap.core.monitor.ShortEngineRegistry
import java.util.Locale

private object FlowColors {
    val Dark = Color(0xFF1F2630)
    val Light = Color(0xFF29313C)
    val Up = Color(0xFF2EBB84)
    val Down = Color(0xFFF2475F)
    val TextMain = Color(0xFFE6EAF0)
    val TextDim = Color(0xFF8A94A3)
    val Neutral = Color(0xFF3A4452)
    val Accent = Color(0xFFF5C84C)
}

private const val TABLE_WIDTH_SHORT_DP = 1_040
private const val TABLE_WIDTH_COMBINED_DP = 1_255

@Composable
fun FlowOrderScreen(
    watchlist: List<WatchlistItem>,
    viewMode: OrderFlowViewMode,
    onViewModeChange: (OrderFlowViewMode) -> Unit
) {
    val shortResults by ShortEngineRegistry.flow.results.collectAsState()
    val midResults by ShortEngineRegistry.flowMid.results.collectAsState()
    val rows = remember(watchlist, shortResults, midResults) {
        projectFlowTableRows(watchlist, shortResults, midResults)
    }

    Column(
        Modifier.fillMaxSize().background(FlowColors.Dark).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ViewModeChip("کوتاه", viewMode == OrderFlowViewMode.SHORT) {
                onViewModeChange(OrderFlowViewMode.SHORT)
            }
            ViewModeChip("کوتاه و میانی", viewMode == OrderFlowViewMode.SHORT_AND_MID) {
                onViewModeChange(OrderFlowViewMode.SHORT_AND_MID)
            }
            Spacer(Modifier.weight(1f))
            Text("${rows.size} نماد", color = FlowColors.TextDim, fontSize = 11.sp)
        }

        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("نماد فعالی در واچ‌لیست وجود ندارد", color = FlowColors.TextDim, fontSize = 13.sp)
            }
        } else {
            Column(
                Modifier.fillMaxSize()
                    .horizontalScroll(rememberScrollState())
                    .verticalScroll(rememberScrollState())
                    .requiredWidth((if (viewMode.showsMidColumns) TABLE_WIDTH_COMBINED_DP else TABLE_WIDTH_SHORT_DP).dp)
            ) {
                FlowTableHeader(showMid = viewMode.showsMidColumns)
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(FlowColors.Neutral))
                rows.forEachIndexed { index, row ->
                    FlowTableLine(
                        symbol = row.symbol,
                        short = row.shortResult,
                        mid = row.midResult,
                        showMid = viewMode.showsMidColumns,
                        striped = index % 2 == 1
                    )
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(FlowColors.Light))
                }
            }
        }
    }
}

@Composable
private fun ViewModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (selected) FlowColors.Accent else FlowColors.Light)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (selected) FlowColors.Dark else FlowColors.TextMain,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun FlowTableHeader(showMid: Boolean) {
    FlowTableRowLayout(background = FlowColors.Light) {
        HeaderCell("نماد", 100)
        HeaderCell("قیمت", 100)
        HeaderCell("امتیاز کوتاه", 105)
        HeaderCell("سیگنال کوتاه", 110)
        if (showMid) {
            HeaderCell("امتیاز میانی", 105)
            HeaderCell("سیگنال میانی", 110)
        }
        HeaderCell("OFI", 95)
        HeaderCell("OFI نرمال", 105)
        HeaderCell("VOI", 85)
        HeaderCell("۱۵ ثانیه", 85)
        HeaderCell("۱ دقیقه", 85)
        HeaderCell("۵ دقیقه", 85)
        HeaderCell("معامله", 85)
    }
}

@Composable
private fun FlowTableLine(
    symbol: String,
    short: FlowEngineResult?,
    mid: FlowMidResult?,
    showMid: Boolean,
    striped: Boolean
) {
    val metrics = short?.metrics
    val midMetrics = mid?.metrics
    FlowTableRowLayout(background = if (striped) FlowColors.Light else FlowColors.Dark) {
        ValueCell(symbol, 100, FlowColors.TextMain, bold = true)
        ValueCell(short?.price?.let(::formatPrice) ?: "—", 100)
        ValueCell(metrics?.score?.let(::formatScore) ?: "—", 105, scoreColor(metrics?.score), bold = true)
        ValueCell(metrics?.bias ?: "—", 110, scoreColor(metrics?.score))
        if (showMid) {
            val midScore = midMetrics?.score
            val midColor = when (midSignalTone(midScore)) {
                MidSignalTone.POSITIVE -> FlowColors.Up
                MidSignalTone.NEGATIVE -> FlowColors.Down
                MidSignalTone.NEUTRAL -> FlowColors.TextDim
            }
            ValueCell(midScore?.let(::formatScore) ?: "—", 105, midColor, bold = true)
            ValueCell(midMetrics?.bias ?: "—", 110, midColor)
        }
        ValueCell(metrics?.ofi?.let(::formatCompact) ?: "—", 95)
        ValueCell(metrics?.ofiN?.let { formatDecimal(it, 2) } ?: "—", 105)
        ValueCell(metrics?.voi?.let { formatDecimal(it * 100.0, 0) + "%" } ?: "—", 85)
        ValueCell(metrics?.ofi10?.let { formatDecimal(it, 2) } ?: "—", 85)
        ValueCell(metrics?.ofi60?.let { formatDecimal(it, 2) } ?: "—", 85)
        ValueCell(metrics?.ofi5m?.let { formatDecimal(it, 2) } ?: "—", 85)
        ValueCell(metrics?.traded?.takeIf { it > 0.0 }?.let(::formatCompact) ?: "—", 85)
    }
}

@Composable
private fun FlowTableRowLayout(
    background: Color,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        Modifier.fillMaxWidth().background(background).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun HeaderCell(text: String, width: Int) {
    Box(Modifier.width(width.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, color = FlowColors.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun ValueCell(text: String, width: Int, color: Color = FlowColors.TextMain, bold: Boolean = false) {
    Box(Modifier.width(width.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

private fun scoreColor(score: Double?): Color = when {
    score == null -> FlowColors.TextDim
    score >= 2.2 -> FlowColors.Up
    score <= -2.2 -> FlowColors.Down
    else -> FlowColors.TextMain
}

private fun formatPrice(value: Double): String =
    if (!value.isFinite()) "—" else String.format(Locale.US, "%,.0f", value)

private fun formatScore(value: Double): String =
    if (!value.isFinite()) "—" else String.format(Locale.US, "%+.1f", value)

private fun formatDecimal(value: Double, digits: Int): String =
    if (!value.isFinite()) "—" else String.format(Locale.US, "%.${digits}f", value)

private fun formatCompact(value: Double): String = when {
    !value.isFinite() -> "—"
    kotlin.math.abs(value) >= 1e9 -> String.format(Locale.US, "%.2fB", value / 1e9)
    kotlin.math.abs(value) >= 1e6 -> String.format(Locale.US, "%.2fM", value / 1e6)
    kotlin.math.abs(value) >= 1e3 -> String.format(Locale.US, "%.1fK", value / 1e3)
    else -> String.format(Locale.US, "%.0f", value)
}
