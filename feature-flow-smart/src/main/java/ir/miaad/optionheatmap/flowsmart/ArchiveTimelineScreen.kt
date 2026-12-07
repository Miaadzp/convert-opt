package ir.miaad.optionheatmap.flowsmart

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.archive.ArchiveDatabase
import ir.miaad.optionheatmap.core.archive.ArchiveDayBlocks
import ir.miaad.optionheatmap.core.archive.ArchiveEngineMinuteData
import ir.miaad.optionheatmap.core.archive.ArchiveEngineType
import ir.miaad.optionheatmap.core.archive.ArchiveHistoryReader
import ir.miaad.optionheatmap.core.archive.ArchiveReadRepository
import ir.miaad.optionheatmap.core.archive.ArchiveMinuteBlock
import ir.miaad.optionheatmap.core.archive.ArchiveTimePolicy
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.data.WatchlistItem
import java.util.Locale

private val ArchiveBackground = Color(0xFF1F2630)
private val ArchivePanel = Color(0xFF29313C)
private val ArchiveGrid = Color(0xFF3A4452)
private val ArchiveText = Color(0xFFE6EAF0)
private val ArchiveMuted = Color(0xFF8A94A3)
private val ArchiveBuy = Color(0xFF2EBB84)
private val ArchiveSell = Color(0xFFF2475F)
private const val TODAY_REFRESH_INTERVAL_MS = 10_000L

internal fun visibleArchiveEngineTypes(viewMode: OrderFlowViewMode): List<ArchiveEngineType> =
    if (viewMode == OrderFlowViewMode.SHORT) {
        listOf(ArchiveEngineType.FLOW_SHORT, ArchiveEngineType.SMART_MONEY_SHORT)
    } else {
        listOf(
            ArchiveEngineType.FLOW_MID,
            ArchiveEngineType.FLOW_SHORT,
            ArchiveEngineType.SMART_MONEY_SHORT,
            ArchiveEngineType.SMART_MONEY_MID
        )
    }

@Composable
internal fun ArchiveTimelineScreen(
    dayKey: String?,
    database: ArchiveDatabase,
    watchlist: List<WatchlistItem>,
    viewMode: OrderFlowViewMode,
    tableRows: List<FlowTableRow>? = null
) {
    var day by remember(dayKey) { mutableStateOf<ArchiveDayBlocks?>(null) }
    var loading by remember(dayKey) { mutableStateOf(true) }
    var error by remember(dayKey) { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<SelectedArchiveCell?>(null) }
    val tableRowsByKey = remember(tableRows) { tableRows.orEmpty().associateBy { it.insCode to it.type } }
    val tableWidth = if (viewMode.showsMidColumns) 1_450.dp else 1_240.dp
    val unifiedRowHeight = 36.dp

    LaunchedEffect(dayKey, database, watchlist) {
        val reader = ArchiveReadRepository(database)
        var lastTodayOutcome: String? = null
        if (dayKey == null) {
            while (true) {
                try {
                    day = reader.readToday(watchlist)
                    error = null
                    val outcome = if (day != null) "OK_WITH_DATA" else "OK_EMPTY"
                    if (lastTodayOutcome != outcome) {
                        DiagnosticLog.i("OH-ArchiveUI", "ARCHIVE_TODAY_READ_$outcome activeWatchlist=${watchlist.size}")
                    }
                    lastTodayOutcome = outcome
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val outcome = "ERROR:${failure.javaClass.name}:${failure.message}"
                    if (lastTodayOutcome != outcome) {
                        DiagnosticLog.e("OH-ArchiveUI", "ARCHIVE_TODAY_READ_FAILED activeWatchlist=${watchlist.size}", failure)
                    }
                    lastTodayOutcome = outcome
                    error = failure.message ?: "خواندن اطلاعات امروز ناموفق بود."
                } finally {
                    loading = false
                }
                delay(TODAY_REFRESH_INTERVAL_MS)
            }
        } else {
            loading = true
            error = null
            try {
                day = reader.readArchiveDay(dayKey)
                DiagnosticLog.i("OH-ArchiveUI", "ARCHIVE_DAY_READ_OK dayKey=$dayKey hasData=${day != null}")
                if (day == null) {
                    DiagnosticLog.w("OH-ArchiveUI", "ARCHIVE_DAY_EMPTY dayKey=$dayKey")
                    error = "برای این تاریخ داده آرشیوی قابل‌نمایش وجود ندارد."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                DiagnosticLog.e("OH-ArchiveUI", "ARCHIVE_DAY_READ_FAILED dayKey=$dayKey", failure)
                error = failure.message ?: "خواندن آرشیو ناموفق بود."
            } finally {
                loading = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(ArchiveBackground).padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "${if (dayKey == null) "تایم‌لاین امروز" else "تایم‌لاین آرشیو"}  •  ${day?.dayKey.orEmpty()}  •  ${ArchiveTimePolicy.MINUTE_COUNT} دقیقه",
            color = ArchiveText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("در حال خواندن آرشیو…", color = ArchiveMuted, fontSize = 12.sp)
            }
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), color = ArchiveMuted, fontSize = 12.sp)
            }
            day?.symbols.isNullOrEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (dayKey == null) "نماد فعالی برای نمایش امروز وجود ندارد." else "برای این روز نمادی در آرشیو ثبت نشده است.", color = ArchiveMuted, fontSize = 12.sp)
            }
            else -> {
                val symbols = day!!.symbols
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(
                        Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())
                    ) {
                        Row(
                            Modifier.background(ArchivePanel).padding(vertical = 0.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (tableRows != null) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                    Box(Modifier.width(tableWidth)) {
                                        FlowTableHeader(viewMode.showsMidColumns, fixedHeight = unifiedRowHeight)
                                    }
                                }
                            } else {
                                ArchiveLabel("نماد / موتور", true)
                            }
                            Row(
                                Modifier.height(unifiedRowHeight),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                for (minuteIndex in 0 until ArchiveTimePolicy.MINUTE_COUNT) {
                                    Box(
                                        Modifier.width(10.dp).height(28.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (minuteIndex % 15 == 0 || minuteIndex == ArchiveTimePolicy.MINUTE_COUNT - 1) {
                                            Text(
                                                minuteLabel(minuteIndex),
                                                color = ArchiveMuted,
                                                fontSize = 6.sp,
                                                textAlign = TextAlign.Center,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        var rowOrdinal = 0
                        symbols.forEach { symbol ->
                            visibleArchiveEngineTypes(viewMode).forEach { engineType ->
                                val rowLabel = when (engineType) {
                                    ArchiveEngineType.FLOW_SHORT -> "جریان سفارش کوتاه"
                                    ArchiveEngineType.FLOW_MID -> "جریان سفارش میانی"
                                    ArchiveEngineType.SMART_MONEY_SHORT -> "پول هوشمند کوتاه"
                                    ArchiveEngineType.SMART_MONEY_MID -> "پول هوشمند میانی"
                                }
                                val byMinute = remember(symbol, engineType) { symbol.minutes.associateBy { it.minuteIndex } }
                                val rowHeight = if (tableRows != null) unifiedRowHeight else 24.dp
                                Row(
                                    Modifier.background(ArchiveBackground),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (tableRows != null) {
                                        val rowType = engineType.toOrderFlowRowType()
                                        val tableRow = tableRowsByKey[symbol.insCode to rowType]
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                            Box(Modifier.width(tableWidth)) {
                                                if (tableRow != null) {
                                                    FlowTableLine(
                                                        tableRow,
                                                        viewMode.showsMidColumns,
                                                        rowOrdinal % 2 == 1,
                                                        fixedHeight = rowHeight
                                                    )
                                                } else {
                                                    Spacer(Modifier.width(tableWidth).height(rowHeight))
                                                }
                                            }
                                        }
                                    } else {
                                        ArchiveLabel("${symbol.symbol}  •  $rowLabel", false, height = rowHeight)
                                    }
                                    Row(
                                        Modifier.height(rowHeight),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        for (minuteIndex in 0 until ArchiveTimePolicy.MINUTE_COUNT) {
                                            val minute = byMinute[minuteIndex]
                                            val data = minute?.dataFor(engineType)
                                            ArchiveMinuteCell(
                                                data = data,
                                                rowHeight = rowHeight,
                                                onClick = {
                                                    selected = SelectedArchiveCell(
                                                        symbol = symbol.symbol,
                                                        engineLabel = rowLabel,
                                                        minuteIndex = minuteIndex,
                                                        data = data
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                                rowOrdinal++
                            }
                            Spacer(Modifier.fillMaxWidth().height(3.dp).background(ArchiveGrid))
                        }
                    }
                }
            }
        }
    }

    selected?.let { cell ->
        ArchiveCellDetails(cell = cell, onDismiss = { selected = null })
    }
}

private data class SelectedArchiveCell(
    val symbol: String,
    val engineLabel: String,
    val minuteIndex: Int,
    val data: ArchiveEngineMinuteData?
)

@Composable
private fun ArchiveLabel(text: String, header: Boolean, height: Dp = 28.dp) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            Modifier.width(178.dp).height(height).padding(horizontal = 4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text,
                color = if (header) ArchiveText else ArchiveMuted,
                fontSize = if (header) 9.sp else 8.sp,
                fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ArchiveMinuteCell(
    data: ArchiveEngineMinuteData?,
    rowHeight: Dp,
    onClick: () -> Unit
) {
    val presentation = data?.let {
        archiveCellPresentation(
            buyScore = it.buyMaxScore,
            sellScore = it.sellMaxAbsScore,
            buyCount = it.buyCount,
            sellCount = it.sellCount,
            firstBuyAtMs = it.firstBuyAtMs,
            firstSellAtMs = it.firstSellAtMs
        )
    }
    val buyColor = data?.let { archiveSignalColor(ArchiveBuy, it.buyMaxScore, it.buyCount) } ?: ArchiveBuy
    val sellColor = data?.let { archiveSignalColor(ArchiveSell, it.sellMaxAbsScore, it.sellCount) } ?: ArchiveSell
    Box(
        Modifier.width(10.dp).height(rowHeight).clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier.width(9.dp).height(11.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xFFEBEDF0))
        ) {
            when {
                presentation == null || (!presentation.hasBuy && !presentation.hasSell) ->
                    Spacer(Modifier.weight(1f).height(11.dp))
                presentation.hasBuy && !presentation.hasSell ->
                    Box(Modifier.weight(1f).height(11.dp).background(buyColor))
                !presentation.hasBuy && presentation.hasSell ->
                    Box(Modifier.weight(1f).height(11.dp).background(sellColor))
                else -> {
                    val leftColor = if (presentation.leftIsBuy) buyColor else sellColor
                    val rightColor = if (presentation.leftIsBuy) sellColor else buyColor
                    Box(Modifier.weight(presentation.leftWeight.toFloat()).height(11.dp).background(leftColor))
                    Box(Modifier.weight(presentation.rightWeight.toFloat()).height(11.dp).background(rightColor))
                }
            }
        }
    }
}

private fun archiveSignalColor(base: Color, score: Double, count: Long): Color {
    val intensity = archiveSignalIntensity(score, count)
    val hex = when {
        intensity < 0.25 -> if (base == ArchiveBuy) 0xFFC6F6D5 else 0xFFFED7D7
        intensity < 0.5 -> if (base == ArchiveBuy) 0xFF9AE6B4 else 0xFFFC8181
        intensity < 0.75 -> if (base == ArchiveBuy) 0xFF48BB78 else 0xFFE53E3E
        else -> if (base == ArchiveBuy) 0xFF276749 else 0xFF9B2C2C
    }
    return Color(hex)
}
private fun ArchiveEngineType.toOrderFlowRowType(): OrderFlowRowType = when (this) {
    ArchiveEngineType.FLOW_SHORT -> OrderFlowRowType.FLOW_SHORT
    ArchiveEngineType.FLOW_MID -> OrderFlowRowType.FLOW_MID
    ArchiveEngineType.SMART_MONEY_SHORT -> OrderFlowRowType.SMART_MONEY_SHORT
    ArchiveEngineType.SMART_MONEY_MID -> OrderFlowRowType.SMART_MONEY_MID
}

private fun ArchiveMinuteBlock.dataFor(type: ArchiveEngineType): ArchiveEngineMinuteData? = when (type) {
    ArchiveEngineType.FLOW_SHORT -> flowShort
    ArchiveEngineType.FLOW_MID -> flowMid
    ArchiveEngineType.SMART_MONEY_SHORT -> smartMoneyShort
    ArchiveEngineType.SMART_MONEY_MID -> smartMoneyMid
}

@Composable
private fun ArchiveCellDetails(cell: SelectedArchiveCell, onDismiss: () -> Unit) {
    val data = cell.data
    val averagePrice = data?.averagePrice?.takeIf { it.isFinite() && it > 0.0 }
    val lastPrice = data?.lastPrice?.takeIf { it.isFinite() && it > 0.0 } ?: averagePrice
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${cell.symbol}  •  ${cell.engineLabel}", fontSize = 15.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("زمان: ${minuteLabel(cell.minuteIndex)}", color = ArchiveMuted, fontSize = 12.sp)
                if (averagePrice != null) {
                    Text("میانگین قیمت: ${formatArchivePrice(averagePrice)}", color = ArchiveText, fontSize = 12.sp)
                }
                if (lastPrice != null && lastPrice != averagePrice) {
                    Text("آخرین قیمت: ${formatArchivePrice(lastPrice)}", color = ArchiveText, fontSize = 12.sp)
                }
                if (averagePrice == null && lastPrice == null) {
                    Text("قیمت: —", color = ArchiveText, fontSize = 12.sp)
                }
                if (data == null || (data.buyMaxScore <= 0.3 && data.sellMaxAbsScore <= 0.3)) {
                    Text("بدون سیگنال", color = ArchiveMuted, fontSize = 12.sp)
                } else {
                    if (data.buyMaxScore > 0.3) {
                        Text("خرید: ${formatArchiveScore(data.buyMaxScore)} (${data.buyCount} بار)", color = ArchiveBuy, fontSize = 12.sp)
                    }
                    if (data.sellMaxAbsScore > 0.3) {
                        Text("فروش: ${formatArchiveScore(data.sellMaxAbsScore)} (${data.sellCount} بار)", color = ArchiveSell, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("بستن") } },
        containerColor = ArchivePanel,
        titleContentColor = ArchiveText,
        textContentColor = ArchiveText
    )
}

private fun minuteLabel(index: Int): String {
    val total = ArchiveTimePolicy.MARKET_START_MINUTE + index
    return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
}

private fun formatArchivePrice(value: Double?): String =
    value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%,.0f", it) } ?: "—"

private fun formatArchiveScore(value: Double): String =
    if (value.isFinite()) String.format(Locale.US, "%.2f", value) else "—"
