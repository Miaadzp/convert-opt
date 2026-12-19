package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.alerts.AlertEntry

/** Shared palette kept for the other tabs, history and diagnostics screens. */
object MonitorColors {
    val Dark = Color(0xFF1F2630)
    val Light = Color(0xFF29313C)
    val Up = Color(0xFF2EBB84)
    val Down = Color(0xFFF2475F)
    val TextMain = Color(0xFFE6EAF0)
    val TextDim = Color(0xFF8A94A3)
    val Neutral = Color(0xFF3A4452)
    val Accent = Color(0xFFF5C84C)
    val Spark = Color(0xFF8EA0B5)
}

enum class QueueState { BUY, SELL, NONE }

data class QueueChartPoint(
    val timestampMs: Long,
    val queueVolume: Double
)

data class MonitorRow(
    val symbol: String,
    val insCode: String = "",
    val changePct: Double,
    val price: Long,
    val queueState: QueueState,
    val queueVolume: Double,
    val queueChangePct: Double?,
    val volumeRatio: Double?,
    val tradable: Boolean?,
    val spark: List<Float>,
    val queueHistory: List<QueueChartPoint> = emptyList(),
    val healthText: String = "",
    val lastUpdateText: String = ""
)

@Composable
fun MonitorScreen(
    rows: List<MonitorRow> = emptyList(),
    alerts: List<AlertEntry> = emptyList(),
    alertFontSp: Float = 10f,
    animationDurationMs: Int = 1_500,
    timerActive: Boolean = false,
    onClearAllAlerts: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    onSymbolLongPress: (MonitorRow) -> Unit = {},
    feedbackMasterEnabled: Boolean = true,
    onFeedbackMasterChange: (Boolean) -> Unit = {},
    onWatchlistClick: () -> Unit = {}
) {
    Column(Modifier.fillMaxSize().background(MonitorPalette.Background)) {
        MonitorHeader(
            symbolCount = rows.size,
            alertCount = alerts.size,
            feedbackMasterEnabled = feedbackMasterEnabled,
            onFeedbackMasterChange = onFeedbackMasterChange,
            onSettingsClick = onSettingsClick,
            onHistoryClick = onHistoryClick,
            onWatchlistClick = onWatchlistClick
        )
        AlertBanner(alerts, alertFontSp, animationDurationMs, timerActive, onClearAllAlerts)
        if (rows.isEmpty()) {
            MonitorEmptyState(Modifier.fillMaxWidth().weight(1f))
        } else {
            MonitorListHeader(
                total = rows.size,
                buyCount = rows.count { it.queueState == QueueState.BUY },
                sellCount = rows.count { it.queueState == QueueState.SELL },
                noneCount = rows.count { it.queueState == QueueState.NONE }
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = rows,
                    key = { _, row -> row.insCode.ifBlank { row.symbol } }
                ) { _, row ->
                    MonitorMarketCard(row = row, onLongPress = { onSymbolLongPress(row) })
                }
            }
        }
    }
}

@Composable
private fun MonitorListHeader(total: Int, buyCount: Int, sellCount: Int, noneCount: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("بازار صف‌ها", color = MonitorPalette.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text("$total نماد", color = MonitorPalette.TextMuted, fontSize = 9.5.sp)
        Spacer(Modifier.weight(1f))
        LegendBadge(MonitorPalette.Green, "خرید $buyCount")
        Spacer(Modifier.width(10.dp))
        LegendBadge(MonitorPalette.Red, "فروش $sellCount")
        if (noneCount > 0) {
            Spacer(Modifier.width(10.dp))
            LegendBadge(MonitorPalette.TextMuted, "بدون صف $noneCount")
        }
    }
}

@Composable
private fun LegendBadge(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, color = MonitorPalette.TextSecondary, fontSize = 9.5.sp, maxLines = 1)
    }
}

@Composable
private fun MonitorEmptyState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        color = MonitorPalette.Yellow.copy(alpha = 0.05f),
                        radius = size.minDimension * 0.48f,
                        center = center
                    )
                    drawCircle(
                        color = MonitorPalette.Yellow.copy(alpha = 0.16f),
                        radius = size.minDimension * 0.36f,
                        center = center,
                        style = Stroke(1.dp.toPx())
                    )
                    drawCircle(
                        color = MonitorPalette.Border,
                        radius = size.minDimension * 0.27f,
                        center = center
                    )
                }
                Box(
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(MonitorPalette.Surface)
                        .border(1.dp, MonitorPalette.Border, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    MarketGlyph(tint = MonitorPalette.Yellow, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.size(18.dp))
            Text(
                text = "در انتظار دریافت داده از TSETMC...",
                color = MonitorPalette.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = "داده‌های صف خرید و فروش پس از دریافت، در همین صفحه نمایش داده می‌شوند.",
                color = MonitorPalette.TextMuted,
                fontSize = 11.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
