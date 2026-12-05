package ir.miaad.optionheatmap.flowsmart

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.heightIn
import ir.miaad.optionheatmap.core.archive.ArchiveDatabase
import ir.miaad.optionheatmap.core.archive.ArchiveDateOption
import ir.miaad.optionheatmap.core.archive.ArchiveHistoryReader
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.data.WatchlistItem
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

private const val TABLE_WIDTH_SHORT_DP = 1_240
private const val TABLE_WIDTH_COMBINED_DP = 1_450

@Composable
fun FlowOrderScreen(
    watchlist: List<WatchlistItem>,
    viewMode: OrderFlowViewMode,
    onViewModeChange: (OrderFlowViewMode) -> Unit
) {
    val flowShort by ShortEngineRegistry.flow.results.collectAsState()
    val flowMid by ShortEngineRegistry.flowMid.results.collectAsState()
    val smartShort by ShortEngineRegistry.smartMoney.results.collectAsState()
    val smartMid by ShortEngineRegistry.smartMoneyMid.results.collectAsState()
    val rows = remember(watchlist, viewMode, flowShort, flowMid, smartShort, smartMid) {
        projectFlowTableRows(watchlist, viewMode, flowShort, flowMid, smartShort, smartMid)
    }
    var helpExpanded by remember { mutableStateOf(false) }
    var selectedArchiveDayKey by remember { mutableStateOf<String?>(null) }
    var archiveDialogOpen by remember { mutableStateOf(false) }
    var archiveLoading by remember { mutableStateOf(false) }
    var archiveDates by remember { mutableStateOf<List<ArchiveDateOption>>(emptyList()) }
    var archiveLoadError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val archiveDatabase = remember(context) { ArchiveDatabase.getInstance(context) }
    val archiveReader = remember(archiveDatabase) { ArchiveHistoryReader(archiveDatabase) }

    Column(Modifier.fillMaxSize().background(FlowColors.Dark).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ViewModeChip("کوتاه", viewMode == OrderFlowViewMode.SHORT) { onViewModeChange(OrderFlowViewMode.SHORT) }
            ViewModeChip("کوتاه و میانی", viewMode == OrderFlowViewMode.SHORT_AND_MID) { onViewModeChange(OrderFlowViewMode.SHORT_AND_MID) }
            ViewModeChip(if (helpExpanded) "بستن راهنما" else "راهنما", helpExpanded) { helpExpanded = !helpExpanded }
            if (selectedArchiveDayKey == null) {
                ViewModeChip("آرشیو", false) {
                    archiveDialogOpen = true
                    scope.launch {
                        archiveLoading = true
                        archiveLoadError = null
                        try {
                            archiveDates = archiveReader.listArchiveDates()
                        } catch (failure: Exception) {
                            archiveLoadError = failure.message ?: "خواندن فهرست آرشیو ناموفق بود."
                            archiveDates = emptyList()
                        } finally {
                            archiveLoading = false
                            archiveDialogOpen = true
                        }
                    }
                }
            } else {
                ViewModeChip("بازگشت به امروز", true) { selectedArchiveDayKey = null }
            }
            Spacer(Modifier.weight(1f))
            Text("${watchlist.count { it.enabled }} نماد فعال", color = FlowColors.TextDim, fontSize = 11.sp)
        }
        if (helpExpanded) FlowOrderHelp()
        if (selectedArchiveDayKey != null) {
            ArchiveTimelineScreen(dayKey = selectedArchiveDayKey!!, database = archiveDatabase)
        } else if (rows.isEmpty()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text("نماد فعالی در واچ‌لیست وجود ندارد", color = FlowColors.TextDim, fontSize = 13.sp)
            }
        } else {
            Column(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())
                    .requiredWidth((if (viewMode.showsMidColumns) TABLE_WIDTH_COMBINED_DP else TABLE_WIDTH_SHORT_DP).dp)
            ) {
                FlowTableHeader(viewMode.showsMidColumns)
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(FlowColors.Neutral))
                rows.forEachIndexed { index, row ->
                    FlowTableLine(row, viewMode.showsMidColumns, index % 2 == 1)
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(FlowColors.Light))
                }
            }
        }
    }

    if (archiveDialogOpen) {
        AlertDialog(
            onDismissRequest = { archiveDialogOpen = false },
            title = { Text("انتخاب روز آرشیو") },
            text = {
                when {
                    archiveLoading -> Text("در حال دریافت تاریخ‌ها…")
                    archiveLoadError != null -> Text(archiveLoadError.orEmpty())
                    archiveDates.isEmpty() -> Text("هنوز روز آرشیویِ دارای داده ثبت نشده است.")
                    else -> Column(
                        Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        archiveDates.forEach { option ->
                            TextButton(
                                onClick = {
                                    selectedArchiveDayKey = option.dayKey
                                    archiveDialogOpen = false
                                }
                            ) { Text(option.dayKey) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { archiveDialogOpen = false }) { Text("بستن") } }
        )
    }
}

@Composable
fun SmartMoneyHelpScreen(viewMode: OrderFlowViewMode, onViewModeChange: (OrderFlowViewMode) -> Unit) {
    var helpExpanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(FlowColors.Dark).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ردپای پول هوشمند", color = FlowColors.TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ViewModeChip("کوتاه", viewMode == OrderFlowViewMode.SHORT) { onViewModeChange(OrderFlowViewMode.SHORT) }
            ViewModeChip("کوتاه و میانی", viewMode == OrderFlowViewMode.SHORT_AND_MID) { onViewModeChange(OrderFlowViewMode.SHORT_AND_MID) }
            ViewModeChip(if (helpExpanded) "بستن راهنما" else "راهنما", helpExpanded) { helpExpanded = !helpExpanded }
        }
        if (helpExpanded) SmartMoneyHelp()
        Text("جدول مستقل پول هوشمند در مرحله ۶ پیاده‌سازی می‌شود.", color = FlowColors.TextDim, fontSize = 13.sp)
    }
}

@Composable
private fun FlowOrderHelp() {
    HelpPanel {
        Text("چیدمان ردیف‌ها", color = FlowColors.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("کوتاه: جریان سفارش کوتاه، سپس پول هوشمند کوتاه. حالت ترکیبی: جریان سفارش میانی، جریان سفارش کوتاه، پول هوشمند کوتاه، پول هوشمند میانی.", color = FlowColors.TextMain, fontSize = 12.sp)
        Text("موتور Flow", color = FlowColors.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("فشار خالص سفارش را از تغییرات بهترین مظنه‌ها (OFI) می‌سنجد و آن را با OFI نرمال، توازن عمق سفارش‌ها (VOI)، بازه‌های زمانی و حجم معامله ترکیب می‌کند.", color = FlowColors.TextMain, fontSize = 12.sp)
        Text("موتور پول هوشمند", color = FlowColors.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("جریان خالص حقیقی و حقوقی، قدرت سرانه خرید به فروش، جذب عرضه/تقاضا، تغییر حجم و توازن عمق سفارش‌ها را بررسی می‌کند.", color = FlowColors.TextMain, fontSize = 12.sp)
        Text("امتیاز و سیگنال میانی", color = FlowColors.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("امتیاز، جمع‌بندی عددی شواهد همان موتور است. در ردیف میانی، امتیاز ۳ یا بیشتر مثبت و امتیاز منفی ۳ یا کمتر منفی می‌شود؛ بین این دو خنثی است. ستون‌های میانی فقط در حالت ترکیبی نمایش داده می‌شوند.", color = FlowColors.TextMain, fontSize = 12.sp)
    }
}

@Composable
private fun SmartMoneyHelp() {
    HelpPanel {
        Text("موتور پول هوشمند", color = FlowColors.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("جریان خالص حقیقی و حقوقی، قدرت سرانه خرید به فروش، جذب عرضه/تقاضا، تغییر حجم و توازن عمق سفارش‌ها را بررسی می‌کند.", color = FlowColors.TextMain, fontSize = 12.sp)
        Text("امتیاز و سیگنال میانی", color = FlowColors.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("امتیاز، جمع‌بندی عددی شواهد موتور است. امتیاز میانی ۳ یا بیشتر مثبت و منفی ۳ یا کمتر منفی است؛ مقادیر بین آن‌ها خنثی‌اند.", color = FlowColors.TextMain, fontSize = 12.sp)
    }
}

@Composable
private fun HelpPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FlowColors.Light).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun ViewModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) FlowColors.Accent else FlowColors.Light)
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (selected) FlowColors.Dark else FlowColors.TextMain, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FlowTableHeader(showMid: Boolean) {
    FlowTableRowLayout(background = FlowColors.Light) {
        HeaderCell("نماد", 90)
        HeaderCell("نوع ردیف", 120)
        HeaderCell("قیمت", 90)
        HeaderCell("امتیاز کوتاه", 100)
        HeaderCell("سیگنال کوتاه", 110)
        if (showMid) {
            HeaderCell("امتیاز میانی", 100)
            HeaderCell("سیگنال میانی", 110)
        }
        HeaderCell("شاخص‌های اختصاصی Flow", 350)
        HeaderCell("شاخص‌های اختصاصی پول هوشمند", 380)
    }
}

@Composable
private fun FlowTableLine(row: FlowTableRow, showMid: Boolean, striped: Boolean) {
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
    val price = when (row.type) {
        OrderFlowRowType.FLOW_SHORT -> row.flowShortResult?.price
        OrderFlowRowType.FLOW_MID -> row.flowMidResult?.price
        OrderFlowRowType.SMART_MONEY_SHORT -> row.smartMoneyShortResult?.price
        OrderFlowRowType.SMART_MONEY_MID -> row.smartMoneyMidResult?.price
    }
    val cellTones = flowTableCellTones(row)
    val shortScoreColor = cellTones.shortScore.color()
    val shortSignalColor = cellTones.shortSignal.color()
    val midScoreColor = cellTones.midScore.color()
    val midSignalColor = cellTones.midSignal.color()
    val flowMetrics = when (row.type) {
        OrderFlowRowType.FLOW_SHORT -> row.flowShortResult?.metrics?.let {
            "OFI ${formatCompact(it.ofi)} • نرمال ${formatDecimal(it.ofiN, 2)} • VOI ${formatDecimal(it.voi, 2)}\n۱۵ث ${formatDecimal(it.ofi10, 2)} • ۱د ${formatDecimal(it.ofi60, 2)} • ۵د ${formatDecimal(it.ofi5m, 2)} • معامله ${formatCompact(it.traded)}"
        }
        OrderFlowRowType.FLOW_MID -> row.flowMidResult?.metrics?.let {
            "OFI ۱۵د ${formatDecimal(it.ofi15, 2)} • OFI ۶۰د ${formatDecimal(it.ofi60, 2)}\nVOI ۳۰د ${formatDecimal(it.voi30, 2)} • نمونه ${it.samples}"
        }
        else -> null
    }
    val smartMetrics = when (row.type) {
        OrderFlowRowType.SMART_MONEY_SHORT -> row.smartMoneyShortResult?.metrics?.let {
            val signs = buildList {
                if (it.absScore >= 1.5) add("جذب")
                if (it.support) add("حمایت")
                if (it.resist) add("مقاومت")
                if (it.power >= 1.7) add("خریدار قوی")
                if (it.power > 0.0 && it.power <= 0.6) add("فروشنده قوی")
                if (it.legNet > 0.0 && it.indNet > 0.0) add("هم‌جهت")
                if (it.legNet < 0.0 && it.indNet < 0.0) add("هم‌جهت−")
            }.joinToString(" · ").ifBlank { "—" }
            "صف ${it.queueReal} • جذب ${formatDecimal(it.absScore, 1)} • قدرت ${formatDecimal(it.power, 2)}× • حقیقی ${formatCompact(it.indNet)} • حقوقی ${formatCompact(it.legNet)}\nنشانه ${signs} • تغییر قیمت ${formatDecimal(it.priceChg, 2)}٪ • تغییر حجم ${formatCompact(it.volDelta)}"
        }
        OrderFlowRowType.SMART_MONEY_MID -> row.smartMoneyMidResult?.metrics?.let {
            "حقیقی ۶۰د ${formatCompact(it.ind60)} • حقوقی ۶۰د ${formatCompact(it.leg60)}\nقدرت ۳۰د ${formatDecimal(it.power30, 2)} • VOI ۳۰د ${formatDecimal(it.voi30, 2)} • نمونه ${it.samples}"
        }
        else -> null
    }

    FlowTableRowLayout(background = if (striped) FlowColors.Light else FlowColors.Dark) {
        ValueCell(row.symbol, 90, FlowColors.TextMain, true)
        ValueCell(row.type.label(), 120, FlowColors.TextDim)
        ValueCell(price?.let(::formatPrice) ?: "—", 90)
        ValueCell(shortScore?.let(::formatScore) ?: "—", 100, shortScoreColor, true)
        ValueCell(shortBias ?: "—", 110, shortSignalColor)
        if (showMid) {
            ValueCell(midScore?.let(::formatScore) ?: "—", 100, midScoreColor, true)
            ValueCell(midBias ?: "—", 110, midSignalColor)
        }
        MetricCell(flowMetrics ?: "—", 350)
        MetricCell(smartMetrics ?: "—", 380)
    }
}

private fun OrderFlowRowType.label(): String = when (this) {
    OrderFlowRowType.FLOW_MID -> "جریان سفارش میانی"
    OrderFlowRowType.FLOW_SHORT -> "جریان سفارش کوتاه"
    OrderFlowRowType.SMART_MONEY_SHORT -> "پول هوشمند کوتاه"
    OrderFlowRowType.SMART_MONEY_MID -> "پول هوشمند میانی"
}

private fun SignalTone.color(): Color = when (this) {
    SignalTone.POSITIVE -> FlowColors.Up
    SignalTone.NEGATIVE -> FlowColors.Down
    SignalTone.NEUTRAL -> FlowColors.TextDim
}

@Composable
private fun FlowTableRowLayout(background: Color, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().background(background).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun HeaderCell(text: String, width: Int) {
    Box(Modifier.width(width.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, color = FlowColors.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun ValueCell(text: String, width: Int, color: Color = FlowColors.TextMain, bold: Boolean = false) {
    Box(Modifier.width(width.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun MetricCell(text: String, width: Int) {
    Box(Modifier.width(width.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, color = FlowColors.TextMain, fontSize = 9.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

private fun formatPrice(value: Double): String = if (!value.isFinite()) "—" else String.format(Locale.US, "%,.0f", value)
private fun formatScore(value: Double): String = if (!value.isFinite()) "—" else String.format(Locale.US, "%+.1f", value)
private fun formatDecimal(value: Double, digits: Int): String = if (!value.isFinite()) "—" else String.format(Locale.US, "%.${digits}f", value)
private fun formatCompact(value: Double): String = when {
    !value.isFinite() -> "—"
    kotlin.math.abs(value) >= 1e9 -> String.format(Locale.US, "%.2fB", value / 1e9)
    kotlin.math.abs(value) >= 1e6 -> String.format(Locale.US, "%.2fM", value / 1e6)
    kotlin.math.abs(value) >= 1e3 -> String.format(Locale.US, "%.1fK", value / 1e3)
    else -> String.format(Locale.US, "%.0f", value)
}
