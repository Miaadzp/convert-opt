package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MonitorHeader(
    symbolCount: Int,
    alertCount: Int,
    feedbackMasterEnabled: Boolean,
    onFeedbackMasterChange: (Boolean) -> Unit,
    onSettingsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onWatchlistClick: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                    .background(Brush.linearGradient(listOf(MonitorPalette.Yellow, MonitorPalette.YellowDeep))),
                contentAlignment = Alignment.Center
            ) {
                MarketGlyph(tint = MonitorPalette.OnYellow, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "رصد صف",
                        color = MonitorPalette.TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                    if (symbolCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        CountPill("$symbolCount نماد")
                    }
                }
                Text(
                    text = "پایش صف‌های خرید و فروش",
                    color = MonitorPalette.TextMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SettingsIconButton(onClick = onSettingsClick)
        }
        Spacer(Modifier.height(9.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FeedbackToggleChip(
                enabled = feedbackMasterEnabled,
                onCheckedChange = onFeedbackMasterChange
            )
            ActionChip(label = "هشدارها", badgeCount = alertCount, onClick = onHistoryClick) {
                BellIcon(tint = MonitorPalette.TextSecondary, modifier = Modifier.size(13.dp))
            }
            ActionChip(label = "واچ‌لیست", onClick = onWatchlistClick) {
                StarIcon(tint = MonitorPalette.TextSecondary, modifier = Modifier.size(13.dp))
            }
            ActionChip(label = "ساختار رصد", onClick = {}) {
                SlidersIcon(
                    tint = MonitorPalette.TextSecondary,
                    modifier = Modifier.size(13.dp),
                    knobFill = MonitorPalette.Surface
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun CountPill(text: String) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(MonitorPalette.YellowSoft)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = MonitorPalette.Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun SettingsIconButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
            .background(Brush.linearGradient(listOf(MonitorPalette.Yellow, MonitorPalette.YellowDeep)))
            .semantics { contentDescription = "تنظیمات" }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GearIcon(tint = MonitorPalette.OnYellow, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun FeedbackToggleChip(enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier.height(32.dp).clip(shape).background(MonitorPalette.Surface)
            .border(1.dp, if (enabled) MonitorPalette.Yellow.copy(alpha = 0.38f) else MonitorPalette.Border, shape)
            .clickable { onCheckedChange(!enabled) }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SpeakerIcon(
            tint = if (enabled) MonitorPalette.Yellow else MonitorPalette.TextMuted,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "صدا/لرزش",
            color = if (enabled) MonitorPalette.TextPrimary else MonitorPalette.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Spacer(Modifier.width(8.dp))
        ToggleTrack(
            checked = enabled,
            modifier = Modifier.width(26.dp).height(14.dp)
        )
    }
}

@Composable
private fun ToggleTrack(checked: Boolean, modifier: Modifier = Modifier) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        drawRoundRect(
            color = if (checked) MonitorPalette.Yellow else MonitorPalette.SurfaceElevated,
            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
        )
        val radius = (size.height / 2f - 1.8.dp.toPx()).coerceAtLeast(1f)
        val centerX = if (checked != isRtl) size.height / 2f else size.width - size.height / 2f
        drawCircle(
            color = if (checked) MonitorPalette.OnYellow else MonitorPalette.TextMuted,
            radius = radius,
            center = Offset(centerX, size.height / 2f)
        )
    }
}

@Composable
private fun ActionChip(
    label: String,
    badgeCount: Int = 0,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier.height(32.dp).clip(shape).background(MonitorPalette.Surface)
            .border(1.dp, MonitorPalette.Border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = MonitorPalette.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        if (badgeCount > 0) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier.defaultMinSize(minWidth = 17.dp, minHeight = 16.dp)
                    .clip(RoundedCornerShape(8.dp)).background(MonitorPalette.Yellow),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    color = MonitorPalette.OnYellow,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp)
                )
            }
        }
    }
}
