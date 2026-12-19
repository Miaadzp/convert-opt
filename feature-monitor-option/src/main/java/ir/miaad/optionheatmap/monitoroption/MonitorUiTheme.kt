package ir.miaad.optionheatmap.monitoroption

import androidx.compose.ui.graphics.Color
import java.util.Locale
import kotlin.math.abs

/**
 * Visual tokens for the queue-monitor tab only. Other tabs keep their existing
 * MonitorColors palette so this redesign stays scoped to this screen.
 */
internal object MonitorPalette {
    val Background = Color(0xFF0B0E11)
    val Surface = Color(0xFF181A20)
    val SurfaceAlt = Color(0xFF1E2329)
    val SurfaceElevated = Color(0xFF252A31)
    val ChartBackground = Color(0xFF11151A)
    val Border = Color(0xFF2B3139)
    val BorderSubtle = Color(0xFF22272F)
    val TextPrimary = Color(0xFFEAECEF)
    val TextSecondary = Color(0xFFB7BDC6)
    val TextMuted = Color(0xFF848E9C)
    val TextDisabled = Color(0xFF5E6673)
    val Yellow = Color(0xFFFCD535)
    val YellowDeep = Color(0xFFF0B90B)
    val OnYellow = Color(0xFF181A20)
    val Green = Color(0xFF0ECB81)
    val Red = Color(0xFFF6465D)
    val GreenSoft = Color(0x240ECB81)
    val RedSoft = Color(0x24F6465D)
    val YellowSoft = Color(0x24FCD535)
    val NeutralSoft = Color(0xFF232830)
}

internal val MonitorAvatarGradients = listOf(
    listOf(Color(0xFFE0A100), Color(0xFF8F5B00)),
    listOf(Color(0xFF4A7DFF), Color(0xFF2440A8)),
    listOf(Color(0xFF9B6BFF), Color(0xFF5327B8)),
    listOf(Color(0xFF14B8A6), Color(0xFF0A6C63)),
    listOf(Color(0xFFFF7A59), Color(0xFFB63B26)),
    listOf(Color(0xFFE85D9A), Color(0xFF942357)),
    listOf(Color(0xFF3E9BFF), Color(0xFF1A4F9E))
)

internal fun fmtPrice(v: Long): String = String.format(Locale.US, "%,d", v)

internal fun fmtShort(n: Double): String = when {
    n >= 1e9 -> String.format(Locale.US, "%.2fB", n / 1e9)
    n >= 1e6 -> String.format(Locale.US, "%.2fM", n / 1e6)
    n >= 1e3 -> String.format(Locale.US, "%.1fK", n / 1e3)
    else -> String.format(Locale.US, "%d", n.toLong())
}

internal fun fmtSigned(v: Double): String =
    if (abs(v) < 0.005) "0.00%" else String.format(Locale.US, "%+.2f%%", v)

internal fun fmtQueueChange(v: Double): String =
    if (abs(v) < 0.05) "0.0%" else String.format(Locale.US, "%+.1f%%", v)
