package com.ontk.musicstats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Набор линейных иконок интерфейса плеера и библиотеки (сетка 24×24, цвет задаётся снаружи). */
enum class Ico {
    CHEVRON_DOWN, GEAR, SHUFFLE, REPEAT, QUEUE, SLIDERS, SHARE, IMAGE, TEXT,
    SEARCH, PLUS, FOLDER, REFRESH, BARS, CLOCK, CLOSE, HEART, SPARK
}

private fun DrawScope.poly(s: Float, tint: Color, st: Stroke, vararg pts: Float) {
    val path = Path()
    var i = 0
    while (i < pts.size) {
        if (i == 0) path.moveTo(pts[i] * s, pts[i + 1] * s) else path.lineTo(pts[i] * s, pts[i + 1] * s)
        i += 2
    }
    drawPath(path, tint, style = st)
}

/**
 * [hole]: цвет фона под иконкой. Нужен только для контурного сердца (HEART без заливки):
 * внутренняя часть закрашивается цветом фона.
 */
@Composable
fun Icon24(
    ico: Ico,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    filled: Boolean = true,
    hole: Color = Color.Transparent
) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.width / 24f
        val st = Stroke(width = 2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun c(x: Float, y: Float) = Offset(x * s, y * s)
        when (ico) {
            Ico.CHEVRON_DOWN -> poly(s, tint, st, 6f, 9f, 12f, 15f, 18f, 9f)
            Ico.GEAR -> {
                drawCircle(tint, 2.6f * s, c(12f, 12f), style = st)
                drawCircle(tint, 6.6f * s, c(12f, 12f), style = st)
                for (k in 0 until 8) {
                    val a = k * Math.PI / 4
                    val x0 = 12f + 7.6f * cos(a).toFloat()
                    val y0 = 12f + 7.6f * sin(a).toFloat()
                    val x1 = 12f + 9.6f * cos(a).toFloat()
                    val y1 = 12f + 9.6f * sin(a).toFloat()
                    drawLine(tint, c(x0, y0), c(x1, y1), strokeWidth = 2.2f * s, cap = StrokeCap.Round)
                }
            }
            Ico.SHUFFLE -> {
                poly(s, tint, st, 3f, 7f, 8f, 7f, 15f, 17f, 20f, 17f)
                poly(s, tint, st, 3f, 17f, 8f, 17f, 15f, 7f, 20f, 7f)
                poly(s, tint, st, 17.5f, 4.5f, 20.5f, 7f, 17.5f, 9.5f)
                poly(s, tint, st, 17.5f, 14.5f, 20.5f, 17f, 17.5f, 19.5f)
            }
            Ico.REPEAT -> {
                poly(s, tint, st, 4f, 12f, 4f, 8f, 20f, 8f)
                poly(s, tint, st, 17f, 5.5f, 20f, 8f, 17f, 10.5f)
                poly(s, tint, st, 20f, 12f, 20f, 16f, 4f, 16f)
                poly(s, tint, st, 7f, 13.5f, 4f, 16f, 7f, 18.5f)
            }
            Ico.QUEUE -> {
                poly(s, tint, st, 4f, 7f, 20f, 7f)
                poly(s, tint, st, 4f, 12f, 20f, 12f)
                poly(s, tint, st, 4f, 17f, 13f, 17f)
            }
            Ico.SLIDERS -> {
                poly(s, tint, st, 3f, 7f, 21f, 7f)
                poly(s, tint, st, 3f, 12f, 21f, 12f)
                poly(s, tint, st, 3f, 17f, 21f, 17f)
                drawCircle(tint, 2.6f * s, c(8f, 7f))
                drawCircle(tint, 2.6f * s, c(16f, 12f))
                drawCircle(tint, 2.6f * s, c(10f, 17f))
            }
            Ico.SHARE -> {
                drawCircle(tint, 2.4f * s, c(6f, 12f), style = st)
                drawCircle(tint, 2.4f * s, c(18f, 6f), style = st)
                drawCircle(tint, 2.4f * s, c(18f, 18f), style = st)
                poly(s, tint, st, 8.2f, 10.9f, 15.8f, 7.1f)
                poly(s, tint, st, 8.2f, 13.1f, 15.8f, 16.9f)
            }
            Ico.IMAGE -> {
                drawRoundRect(tint, c(3.5f, 5f), Size(17f * s, 14f * s), CornerRadius(2.5f * s), style = st)
                poly(s, tint, st, 5f, 17f, 10f, 12f, 13.5f, 15f, 16.5f, 12f, 19f, 15f)
                drawCircle(tint, 1.6f * s, c(8.5f, 9.5f))
            }
            Ico.TEXT -> {
                drawRoundRect(tint, c(5.5f, 3.5f), Size(13f * s, 17f * s), CornerRadius(2.5f * s), style = st)
                poly(s, tint, st, 9f, 8.5f, 15f, 8.5f)
                poly(s, tint, st, 9f, 12.5f, 15f, 12.5f)
                poly(s, tint, st, 9f, 16.5f, 12.5f, 16.5f)
            }
            Ico.SEARCH -> {
                drawCircle(tint, 5.8f * s, c(10.5f, 10.5f), style = st)
                poly(s, tint, st, 14.8f, 14.8f, 20f, 20f)
            }
            Ico.PLUS -> {
                poly(s, tint, st, 12f, 5f, 12f, 19f)
                poly(s, tint, st, 5f, 12f, 19f, 12f)
            }
            Ico.FOLDER -> poly(s, tint, st, 3f, 6.5f, 9f, 6.5f, 11f, 9f, 21f, 9f, 21f, 19f, 3f, 19f, 3f, 6.5f)
            Ico.REFRESH -> {
                drawArc(
                    tint, startAngle = -40f, sweepAngle = 290f, useCenter = false,
                    topLeft = c(5f, 5f), size = Size(14f * s, 14f * s), style = st
                )
                poly(s, tint, st, 16.5f, 2.5f, 17.8f, 6.8f, 13.5f, 7.6f)
            }
            Ico.BARS -> {
                drawRoundRect(tint, c(4.5f, 11f), Size(3.6f * s, 8f * s), CornerRadius(1.8f * s))
                drawRoundRect(tint, c(10.2f, 4f), Size(3.6f * s, 15f * s), CornerRadius(1.8f * s))
                drawRoundRect(tint, c(15.9f, 8f), Size(3.6f * s, 11f * s), CornerRadius(1.8f * s))
            }
            Ico.CLOCK -> {
                drawCircle(tint, 8.5f * s, c(12f, 12f), style = st)
                poly(s, tint, st, 12f, 7f, 12f, 12f, 15.5f, 14f)
            }
            Ico.CLOSE -> {
                poly(s, tint, st, 6f, 6f, 18f, 18f)
                poly(s, tint, st, 18f, 6f, 6f, 18f)
            }
            Ico.HEART -> {
                fun heart(color: Color, k: Float, cy: Float) {
                    val cx = 12f
                    val r = 5.8f * k
                    drawCircle(color, r * s, c(cx - 4.1f * k, cy - 4.1f * k))
                    drawCircle(color, r * s, c(cx + 4.1f * k, cy - 4.1f * k))
                    val path = Path().apply {
                        moveTo(cx * s, (cy + 8.4f * k) * s)
                        lineTo((cx + 8.2f * k) * s, cy * s)
                        lineTo(cx * s, (cy - 8.2f * k) * s)
                        lineTo((cx - 8.2f * k) * s, cy * s)
                        close()
                    }
                    drawPath(path, color)
                }
                heart(tint, 1f, 12.6f)
                if (!filled) heart(hole, 0.58f, 12.2f)
            }
            Ico.SPARK -> {
                val path = Path().apply {
                    moveTo(12f * s, 3f * s); lineTo(14f * s, 10f * s); lineTo(21f * s, 12f * s)
                    lineTo(14f * s, 14f * s); lineTo(12f * s, 21f * s); lineTo(10f * s, 14f * s)
                    lineTo(3f * s, 12f * s); lineTo(10f * s, 10f * s); close()
                }
                drawPath(path, tint)
            }
        }
    }
}