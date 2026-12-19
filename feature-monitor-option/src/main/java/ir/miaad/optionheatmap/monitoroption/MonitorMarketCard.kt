package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun MonitorMarketCard(row: MonitorRow, onLongPress: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    var chartInspecting by remember(row.insCode) { mutableStateOf(false) }
    var selectedIndex by remember(row.insCode) { mutableStateOf<Int?>(null) }
    val latestOnLongPress by rememberUpdatedState(onLongPress)

    Box(
        modifier = Modifier.fillMaxWidth().clip(shape).background(MonitorPalette.Surface)
            .border(1.dp, MonitorPalette.Border, shape)
            .pointerInput(row.insCode) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val timedOut = withTimeoutOrNull(2_000L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) return@withTimeoutOrNull false
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (dx * dx + dy * dy > viewConfiguration.touchSlop * viewConfiguration.touchSlop) {
                                return@withTimeoutOrNull false
                            }
                        }
                        false
                    } == null
                    if (timedOut) {
                        if (!chartInspecting) latestOnLongPress()
                        waitForUpOrCancellation()
                    }
                }
            }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolAvatar(symbol = row.symbol, tradable = row.tradable)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = row.symbol.ifBlank { "—" },
                        color = MonitorPalette.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    QueueStateBadge(row.queueState)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = fmtPrice(row.price),
                        color = MonitorPalette.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    ChangeChip(row.changePct)
                }
            }

            Spacer(Modifier.height(8.dp))

            Box(Modifier.fillMaxWidth()) {
                val noQueue = row.queueState == QueueState.NONE
                val queueChange = row.queueChangePct
                val queueChangeText = if (noQueue || queueChange == null) "—" else fmtQueueChange(queueChange)
                val queueChangeColor = when {
                    noQueue || queueChange == null -> MonitorPalette.TextMuted
                    queueChange < -0.05 -> MonitorPalette.Red
                    abs(queueChange) < 0.05 -> MonitorPalette.TextMuted
                    else -> MonitorPalette.TextPrimary
                }
                val ratio = row.volumeRatio
                val ratioText = if (ratio == null) "—" else String.format(Locale.US, "x%.1f", ratio)
                val ratioColor = when {
                    ratio == null -> MonitorPalette.TextMuted
                    ratio >= 3.0 -> MonitorPalette.Red
                    else -> MonitorPalette.TextPrimary
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QueueMetric(
                        label = "حجم صف",
                        value = if (noQueue) "—" else fmtShort(row.queueVolume),
                        valueColor = if (noQueue) MonitorPalette.TextMuted else MonitorPalette.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    QueueMetric(
                        label = "تغییر صف",
                        value = queueChangeText,
                        valueColor = queueChangeColor,
                        modifier = Modifier.weight(1f)
                    )
                    QueueMetric(
                        label = "حجم/میانگین",
                        value = ratioText,
                        valueColor = ratioColor,
                        modifier = Modifier.weight(1f)
                    )
                    QueueHistorySparkline(
                        points = row.queueHistory,
                        selectedIndex = selectedIndex,
                        selectionKey = row.insCode,
                        onSelectedIndexChange = { selectedIndex = it },
                        onInspectingChange = { chartInspecting = it },
                        modifier = Modifier.weight(1.25f).height(38.dp)
                    )
                }
            }
        }

        val selected = selectedIndex
        if (selected != null && selected in row.queueHistory.indices) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 4.dp)
            ) {
                QueuePointTooltip(
                    points = row.queueHistory,
                    index = selected,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        val sideAccent = when (row.queueState) {
            QueueState.BUY -> MonitorPalette.Green
            QueueState.SELL -> MonitorPalette.Red
            QueueState.NONE -> null
        }
        if (sideAccent != null) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier.align(Alignment.CenterStart).width(3.dp).fillMaxHeight()
                        .background(sideAccent)
                )
            }
        }
    }
}

@Composable
private fun QueueMetric(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = label,
            color = MonitorPalette.TextMuted,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SymbolAvatar(symbol: String, tradable: Boolean?) {
    val gradient = MonitorAvatarGradients[(symbol.hashCode().ushr(1)) % MonitorAvatarGradients.size]
    Box(Modifier.size(34.dp)) {
        Box(
            modifier = Modifier.fillMaxSize().clip(CircleShape)
                .background(Brush.linearGradient(gradient))
                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = symbol.trim().take(1).ifBlank { "?" },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
        if (tradable != null) {
            Box(
                modifier = Modifier.align(Alignment.BottomEnd).size(11.dp).clip(CircleShape)
                    .background(MonitorPalette.Surface).padding(2.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                        .background(if (tradable) MonitorPalette.Green else MonitorPalette.Red)
                )
            }
        }
    }
}

@Composable
private fun QueueStateBadge(state: QueueState) {
    val (label, color, background) = when (state) {
        QueueState.BUY -> Triple("صف خرید", MonitorPalette.Green, MonitorPalette.GreenSoft)
        QueueState.SELL -> Triple("صف فروش", MonitorPalette.Red, MonitorPalette.RedSoft)
        QueueState.NONE -> Triple("بدون صف", MonitorPalette.TextMuted, MonitorPalette.NeutralSoft)
    }
    Row(
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(background)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state != QueueState.NONE) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(4.dp))
        }
        Text(text = label, color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ChangeChip(pct: Double) {
    val isUp = pct > 0.005
    val isDown = pct < -0.005
    val color = when {
        isUp -> MonitorPalette.Green
        isDown -> MonitorPalette.Red
        else -> MonitorPalette.TextMuted
    }
    val background = when {
        isUp -> MonitorPalette.GreenSoft
        isDown -> MonitorPalette.RedSoft
        else -> MonitorPalette.NeutralSoft
    }
    Row(
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(background)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isUp || isDown) {
            TriangleArrow(up = isUp, color = color, modifier = Modifier.size(6.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(
            text = fmtSigned(pct),
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun TriangleArrow(up: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            if (up) {
                moveTo(size.width / 2f, 0f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
            } else {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2f, size.height)
            }
            close()
        }
        drawPath(path, color = color)
    }
}

@Composable
private fun MonitorHealthLine(healthText: String, updateText: String) {
    val healthColor = when {
        healthText.contains("خطا") -> MonitorPalette.Red
        healthText.contains("قدیمی") || healthText.contains("انتظار") -> MonitorPalette.Yellow
        else -> MonitorPalette.Green
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (healthText.isNotBlank()) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(healthColor))
            Spacer(Modifier.width(5.dp))
            Text(
                text = healthText,
                modifier = Modifier.weight(1f),
                color = MonitorPalette.TextMuted,
                fontSize = 8.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (updateText.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = updateText,
                color = MonitorPalette.TextMuted,
                fontSize = 8.5.sp,
                maxLines = 1
            )
        }
    }
}
