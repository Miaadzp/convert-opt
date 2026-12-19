package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun DrawScope.iconStroke(widthDp: Float = 1.6f): Stroke = Stroke(
    width = widthDp.dp.toPx(),
    cap = StrokeCap.Round,
    join = StrokeJoin.Round
)

/** Small candlestick mark used as the section glyph. */
@Composable
internal fun MarketGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bodyW = w * 0.17f
        val wick = iconStroke(1.6f)
        val candles = listOf(
            Triple(0.22f, 0.26f to 0.84f, 0.42f to 0.70f),
            Triple(0.50f, 0.10f to 0.64f, 0.18f to 0.48f),
            Triple(0.78f, 0.32f to 0.90f, 0.46f to 0.80f)
        )
        candles.forEachIndexed { index, (cx, wickRange, bodyRange) ->
            val x = cx * w
            val candleColor = if (index == 1) tint else tint.copy(alpha = 0.65f)
            drawLine(
                color = candleColor,
                start = Offset(x, wickRange.first * h),
                end = Offset(x, wickRange.second * h),
                strokeWidth = wick.width,
                cap = StrokeCap.Round
            )
            drawRoundRect(
                color = tint,
                topLeft = Offset(x - bodyW / 2f, bodyRange.first * h),
                size = Size(bodyW, (bodyRange.second - bodyRange.first) * h),
                cornerRadius = CornerRadius(bodyW * 0.28f, bodyW * 0.28f)
            )
        }
    }
}

@Composable
internal fun GearIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val c = Offset(w / 2f, h / 2f)
        val stroke = iconStroke(1.6f)
        for (i in 0 until 8) {
            val angle = (i * 45.0) * PI / 180.0
            val dirX = cos(angle).toFloat()
            val dirY = sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(c.x + dirX * w * 0.31f, c.y + dirY * h * 0.31f),
                end = Offset(c.x + dirX * w * 0.44f, c.y + dirY * h * 0.44f),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round
            )
        }
        drawCircle(color = tint, radius = w * 0.29f, center = c, style = Stroke(stroke.width))
        drawCircle(color = tint, radius = w * 0.075f, center = c)
    }
}

@Composable
internal fun BellIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = iconStroke(1.5f)
        val bell = Path().apply {
            moveTo(0.17f * w, 0.72f * h)
            lineTo(0.28f * w, 0.58f * h)
            lineTo(0.28f * w, 0.40f * h)
            cubicTo(0.28f * w, 0.22f * h, 0.40f * w, 0.15f * h, 0.50f * w, 0.15f * h)
            cubicTo(0.60f * w, 0.15f * h, 0.72f * w, 0.22f * h, 0.72f * w, 0.40f * h)
            lineTo(0.72f * w, 0.58f * h)
            lineTo(0.83f * w, 0.72f * h)
            close()
        }
        drawPath(bell, color = tint, style = stroke)
        drawLine(
            color = tint,
            start = Offset(0.50f * w, 0.08f * h),
            end = Offset(0.50f * w, 0.15f * h),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(0.50f * w, 0.86f * h))
    }
}

@Composable
internal fun SlidersIcon(tint: Color, modifier: Modifier = Modifier, knobFill: Color = MonitorPalette.Surface) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = iconStroke(1.5f)
        val rows = listOf(0.24f to 0.36f, 0.50f to 0.68f, 0.76f to 0.46f)
        rows.forEach { (yFraction, knobFraction) ->
            val y = yFraction * h
            drawLine(
                color = tint,
                start = Offset(0.10f * w, y),
                end = Offset(0.90f * w, y),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round
            )
            drawCircle(color = knobFill, radius = 0.15f * w, center = Offset(knobFraction * w, y))
            drawCircle(color = tint, radius = 0.10f * w, center = Offset(knobFraction * w, y), style = Stroke(stroke.width))
        }
    }
}

@Composable
internal fun StarIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f + h * 0.03f
        val outer = w * 0.43f
        val inner = outer * 0.45f
        val star = Path()
        for (i in 0 until 10) {
            val angle = (-90.0 + i * 36.0) * PI / 180.0
            val radius = if (i % 2 == 0) outer else inner
            val x = cx + cos(angle).toFloat() * radius
            val y = cy + sin(angle).toFloat() * radius
            if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
        }
        star.close()
        drawPath(star, color = tint, style = iconStroke(1.5f))
    }
}

@Composable
internal fun SpeakerIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = iconStroke(1.5f)
        val body = Path().apply {
            moveTo(0.10f * w, 0.40f * h)
            lineTo(0.30f * w, 0.40f * h)
            lineTo(0.52f * w, 0.20f * h)
            lineTo(0.52f * w, 0.80f * h)
            lineTo(0.30f * w, 0.60f * h)
            lineTo(0.10f * w, 0.60f * h)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        drawArc(
            color = tint,
            startAngle = -52f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = Offset(0.48f * w, 0.28f * h),
            size = Size(0.38f * w, 0.44f * h),
            style = stroke
        )
        drawArc(
            color = tint.copy(alpha = 0.68f),
            startAngle = -50f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(0.48f * w, 0.10f * h),
            size = Size(0.46f * w, 0.80f * h),
            style = stroke
        )
    }
}
