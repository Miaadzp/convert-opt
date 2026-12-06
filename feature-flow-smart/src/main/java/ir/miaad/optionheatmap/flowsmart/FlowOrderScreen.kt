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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.ShortEngineRegistry
import ir.miaad.optionheatmap.flowsmart.SmartMoneyViewMode
import ir.miaad.optionheatmap.flowsmart.SmartMoneyTableRow
import ir.miaad.optionheatmap.flowsmart.projectSmartMoneyTableRows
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
                ViewModeChip("امروز", true) { selectedArchiveDayKey = null }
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
                ViewModeChip("بازگشت به امروز", true) {
                    selectedArchiveDayKey = null
                }
            }
            Spacer(Modifier.weight(1f))
            Text("${watchlist.count { it.enabled }} نماد فعال", color = FlowColors.TextDim, fontSize = 11.sp)
        }
        if (helpExpanded) FlowOrderHelp()
        if (selectedArchiveDayKey != null) {
            ArchiveTimelineScreen(
                dayKey = selectedArchiveDayKey,
                database = archiveDatabase,
                watchlist = watchlist,
                viewMode = viewMode
            )
        } else {
            ArchiveTimelineScreen(
                dayKey = null,
                database = archiveDatabase,
                watchlist = watchlist,
                viewMode = viewMode
            )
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
fun SmartMoneyTableScreen(
    watchlist: List<WatchlistItem>,
    viewMode: SmartMoneyViewMode,
    onViewModeChange: (SmartMoneyViewMode) -> Unit,
    flowViewMode: OrderFlowViewMode,
    onFlowViewModeChange: (OrderFlowViewMode) -> Unit
) {
    val shortResults by ShortEngineRegistry.smartMoney.results.collectAsState()
    val midResults by ShortEngineRegistry.smartMoneyMid.results.collectAsState()
    val rows = remember(watchlist, viewMode, shortResults, midResults) {
        projectSmartMoneyTableRows(watchlist, viewMode, shortResults, midResults)
    }
    val flowShort by ShortEngineRegistry.flow.results.collectAsState()
    val flowMid by ShortEngineRegistry.flowMid.results.collectAsState()
    val smartShort by ShortEngineRegistry.smartMoney.results.collectAsState()
    val smartMid by ShortEngineRegistry.smartMoneyMid.results.collectAsState()
    val flowRows = remember(watchlist, flowViewMode, flowShort, flowMid, smartShort, smartMid) {
        projectFlowTableRows(watchlist, flowViewMode, flowShort, flowMid, smartShort, smartMid)
    }
    var helpExpanded by remember { mutableStateOf(false) }
    val tableWidth = if (viewMode == SmartMoneyViewMode.SHORT) 1_030 else 810
    val flowTableWidth = if (flowViewMode.showsMidColumns) TABLE_WIDTH_COMBINED_DP else TABLE_WIDTH_SHORT_DP

    Column(Modifier.fillMaxSize().background(FlowColors.Dark).padding(10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ردپای پول هوشمند", color = FlowColors.TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ViewModeChip("کوتاه", viewMode == SmartMoneyViewMode.SHORT) { onViewModeChange(SmartMoneyViewMode.SHORT) }
            ViewModeChip("میانی", viewMode == SmartMoneyViewMode.MID) { onViewModeChange(SmartMoneyViewMode.MID) }
            ViewModeChip(if (helpExpanded) "بستن راهنما" else "راهنما", helpExpanded) { helpExpanded = !helpExpanded }
        }
        if (helpExpanded) SmartMoneyHelp()
        Text("${rows.size} نماد فعال", color = FlowColors.TextDim, fontSize = 11.sp)
        if (rows.isEmpty()) Text("نماد فعالی در واچ‌لیست وجود ندارد", color = FlowColors.TextDim, fontSize = 13.sp)
        else Column(Modifier.horizontalScroll(rememberScrollState()).width(tableWidth.dp)) {
            SmartMoneyTableHeader(viewMode)
            rows.forEachIndexed { index, row -> SmartMoneyTableLine(row, viewMode, index % 2 == 1) }
        }

        Text("جدول جریان سفارش", color = FlowColors.TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ViewModeChip("کوتاه", flowViewMode == OrderFlowViewMode.SHORT) { onFlowViewModeChange(OrderFlowViewMode.SHORT) }
            ViewModeChip("کوتاه و میانی", flowViewMode == OrderFlowViewMode.SHORT_AND_MID) { onFlowViewModeChange(OrderFlowViewMode.SHORT_AND_MID) }
        }
        Text("${flowRows.size} ردیف داده", color = FlowColors.TextDim, fontSize = 11.sp)
        if (flowRows.isEmpty()) Text("داده‌ای برای جدول جریان سفارش وجود ندارد", color = FlowColors.TextDim, fontSize = 13.sp)
        else Column(Modifier.horizontalScroll(rememberScrollState()).width(flowTableWidth.dp)) {
            FlowTableHeader(flowViewMode.showsMidColumns, fixedHeight = 18.dp)
            flowRows.forEachIndexed { index, row ->
                FlowTableLine(row, flowViewMode.showsMidColumns, index % 2 == 1, fixedHeight = 14.dp,
                    showSymbol = index == 0 || flowRows[index - 1].insCode != row.insCode)
            }
        }
    }
}
@Composable
private fun SmartMoneyTableHeader(viewMode: SmartMoneyViewMode) {
    FlowTableRowLayout(background = FlowColors.Light) {
        HeaderCell("قیمت", 85)
        HeaderCell(if (viewMode == SmartMoneyViewMode.SHORT) "امتیاز" else "امتیاز میانی", 90)
        HeaderCell("سیگنال", 100)
        if (viewMode == SmartMoneyViewMode.SHORT) {
            HeaderCell("صف", 85)
            HeaderCell("جذب", 75)
            HeaderCell("قدرت", 75)
            HeaderCell("خالص حقیقی", 100)
            HeaderCell("خالص حقوقی", 100)
            HeaderCell("نشانه", 230)
        } else {
            HeaderCell("حقیقی ۶۰د", 100)
            HeaderCell("حقوقی ۶۰د", 100)
            HeaderCell("قدرت ۳۰د", 85)
            HeaderCell("VOI ۳۰د", 85)
            HeaderCell("نمونه‌ها", 75)
        }
        HeaderCell("نماد", 90)
    }
}

@Composable
private fun SmartMoneyTableLine(row: SmartMoneyTableRow, viewMode: SmartMoneyViewMode, striped: Boolean) {
    val short = row.shortResult
    val mid = row.midResult
    val score = if (viewMode == SmartMoneyViewMode.SHORT) short?.metrics?.score else mid?.metrics?.score
    val bias = if (viewMode == SmartMoneyViewMode.SHORT) short?.metrics?.bias else mid?.metrics?.bias
    val tone = if (viewMode == SmartMoneyViewMode.SHORT) {
        shortSignalTone(OrderFlowRowType.SMART_MONEY_SHORT, score)
    } else {
        midSignalTone(score)
    }
    val signalColor = if (score?.isFinite() == true && !bias.isNullOrBlank()) tone.color() else FlowColors.TextDim

    FlowTableRowLayout(background = if (striped) FlowColors.Light else FlowColors.Dark) {
        val price = if (viewMode == SmartMoneyViewMode.SHORT) short?.price else mid?.price
        ValueCell(price?.let(::formatPrice) ?: "—", 85)
        ValueCell(score?.let(::formatScore) ?: "—", 90, if (score?.isFinite() == true) tone.color() else FlowColors.TextDim, true)
        ValueCell(bias ?: "—", 100, signalColor)

        if (viewMode == SmartMoneyViewMode.SHORT) {
            val m = short?.metrics
            val queueColor = when (m?.queueReal) {
                "صف خرید" -> FlowColors.Up
                "صف فروش" -> FlowColors.Down
                else -> FlowColors.TextDim
            }
            val signs = buildList {
                if ((m?.absScore ?: 0.0) >= 1.5) add("جذب")
                if (m?.support == true) add("حمایت")
                if (m?.resist == true) add("مقاومت")
                if ((m?.power ?: 0.0) >= 1.7) add("خریدار قوی")
                if ((m?.power ?: 0.0) > 0.0 && (m?.power ?: 0.0) <= 0.6) add("فروشنده قوی")
                if ((m?.legNet ?: 0.0) > 0.0 && (m?.indNet ?: 0.0) > 0.0) add("هم‌جهت")
                if ((m?.legNet ?: 0.0) < 0.0 && (m?.indNet ?: 0.0) < 0.0) add("هم‌جهت−")
            }.joinToString(" · ").ifBlank { "—" }
            ValueCell(m?.queueReal ?: "—", 85, queueColor)
            ValueCell(m?.absScore?.let { formatDecimal(it, 1) } ?: "—", 75)
            val powerColor = when {
                (m?.power ?: 0.0) >= 1.5 -> FlowColors.Up
                (m?.power ?: 1.0) > 0.0 && (m?.power ?: 1.0) < 0.7 -> FlowColors.Down
                else -> FlowColors.TextMain
            }
            ValueCell(m?.power?.let { formatDecimal(it, 1) + "×" } ?: "—", 75, powerColor)
            ValueCell(m?.indNet?.let(::formatCompact) ?: "—", 100, when {
                (m?.indNet ?: 0.0) > 0.0 -> FlowColors.Up
                (m?.indNet ?: 0.0) < 0.0 -> FlowColors.Down
                else -> FlowColors.TextMain
            })
            ValueCell(m?.legNet?.let(::formatCompact) ?: "—", 100, when {
                (m?.legNet ?: 0.0) > 0.0 -> FlowColors.Up
                (m?.legNet ?: 0.0) < 0.0 -> FlowColors.Down
                else -> FlowColors.TextMain
            })
            MetricCell(signs, 230)
        } else {
            val m = mid?.metrics
            ValueCell(m?.ind60?.let(::formatCompact) ?: "—", 100, when {
                (m?.ind60 ?: 0.0) > 0.0 -> FlowColors.Up
                (m?.ind60 ?: 0.0) < 0.0 -> FlowColors.Down
                else -> FlowColors.TextMain
            })
            ValueCell(m?.leg60?.let(::formatCompact) ?: "—", 100, when {
                (m?.leg60 ?: 0.0) > 0.0 -> FlowColors.Up
                (m?.leg60 ?: 0.0) < 0.0 -> FlowColors.Down
                else -> FlowColors.TextMain
            })
            val powerColor = when {
                (m?.power30 ?: 0.0) >= 1.5 -> FlowColors.Up
                (m?.power30 ?: 1.0) > 0.0 && (m?.power30 ?: 1.0) < 0.7 -> FlowColors.Down
                else -> FlowColors.TextMain
            }
            ValueCell(m?.power30?.let { formatDecimal(it, 1) + "×" } ?: "—", 85, powerColor)
            ValueCell(m?.voi30?.let { formatDecimal(it * 100.0, 0) + "%" } ?: "—", 85)
            ValueCell(m?.samples?.toString() ?: "—", 75)
        }
        ValueCell(row.symbol, 90, FlowColors.TextMain, true)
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
internal fun FlowTableHeader(showMid: Boolean, fixedHeight: Dp? = null) {
    val compact = fixedHeight != null
    FlowTableRowLayout(background = FlowColors.Light, fixedHeight = fixedHeight) {
        HeaderCell("نماد", 90, compact = compact)
        HeaderCell("نوع ردیف", 120, compact = compact)
        HeaderCell("قیمت", 90, compact = compact)
        HeaderCell("امتیاز کوتاه", 100, compact = compact)
        HeaderCell("سیگنال کوتاه", 110, compact = compact)
        if (showMid) {
            HeaderCell("امتیاز میانی", 100, compact = compact)
            HeaderCell("سیگنال میانی", 110, compact = compact)
        }
        HeaderCell("شاخص‌های اختصاصی Flow", 350, compact = compact)
        HeaderCell("شاخص‌های اختصاصی پول هوشمند", 380, compact = compact)
    }
}

@Composable
internal fun FlowTableLine(row: FlowTableRow, showMid: Boolean, striped: Boolean, fixedHeight: Dp? = null, showSymbol: Boolean = true) {
    val compact = fixedHeight != null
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

    FlowTableRowLayout(background = if (striped) FlowColors.Light else FlowColors.Dark, fixedHeight = fixedHeight) {
        ValueCell(if (showSymbol) row.symbol else "", 90, FlowColors.TextMain, true, compact = compact)
        ValueCell(row.type.label(), 120, FlowColors.TextDim, compact = compact)
        ValueCell(price?.let(::formatPrice) ?: "—", 90, compact = compact)
        ValueCell(shortScore?.let(::formatScore) ?: "—", 100, shortScoreColor, true, compact = compact)
        ValueCell(shortBias ?: "—", 110, shortSignalColor, compact = compact)
        if (showMid) {
            ValueCell(midScore?.let(::formatScore) ?: "—", 100, midScoreColor, true, compact = compact)
            ValueCell(midBias ?: "—", 110, midSignalColor, compact = compact)
        }
        MetricCell(flowMetrics ?: "—", 350, compact = compact)
        MetricCell(smartMetrics ?: "—", 380, compact = compact)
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
private fun FlowTableRowLayout(
    background: Color,
    fixedHeight: Dp? = null,
    content: @Composable RowScope.() -> Unit
) {
    val rowModifier = Modifier.fillMaxWidth().background(background)
    Row(
        if (fixedHeight == null) rowModifier.padding(vertical = 7.dp) else rowModifier.height(fixedHeight),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun HeaderCell(text: String, width: Int, compact: Boolean = false) {
    Box(Modifier.width(width.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, color = FlowColors.TextDim, fontSize = if (compact) 8.sp else 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun ValueCell(text: String, width: Int, color: Color = FlowColors.TextMain, bold: Boolean = false, compact: Boolean = false) {
    Box(Modifier.width(width.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontSize = if (compact) 7.sp else 10.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun MetricCell(text: String, width: Int, compact: Boolean = false) {
    Box(Modifier.width(width.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(if (compact) text.replace("\n", " • ") else text, color = FlowColors.TextMain, fontSize = if (compact) 6.sp else 9.sp, textAlign = TextAlign.Center, maxLines = if (compact) 1 else 2, overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip)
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
