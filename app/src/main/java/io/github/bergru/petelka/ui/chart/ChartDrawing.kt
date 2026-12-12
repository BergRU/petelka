// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.chart.ChartSymbol
import io.github.bergru.petelka.engine.chart.Shape

/** Тёмные или светлые чернила знака, чтобы он был виден на любом цвете клетки. */
fun inkFor(argb: Int): Color {
    val r = (argb shr 16 and 0xFF) / 255f
    val g = (argb shr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val lum = 0.299f * r + 0.587f * g + 0.114f * b
    return if (lum > 0.55f) Color(0xFF3A2A22) else Color.White
}

/** Нарисовать знак в квадрате со стороной [cs] с левым верхним углом ([left], [top]). */
fun DrawScope.drawChartSymbol(s: ChartSymbol, left: Float, top: Float, cs: Float, ink: Color) {
    val stroke = (cs * 0.08f).coerceAtLeast(1.5f)
    for (sh in s.shapes) when (sh) {
        is Shape.Line -> drawLine(
            ink, Offset(left + sh.x1 * cs, top + sh.y1 * cs), Offset(left + sh.x2 * cs, top + sh.y2 * cs),
            strokeWidth = stroke, cap = StrokeCap.Round,
        )
        is Shape.Circle -> {
            val c = Offset(left + sh.cx * cs, top + sh.cy * cs)
            if (sh.filled) drawCircle(ink, sh.r * cs, c) else drawCircle(ink, sh.r * cs, c, style = Stroke(stroke))
        }
        is Shape.Box -> drawRect(
            if (sh.filled) ink.copy(alpha = 0.35f) else ink,
            Offset(left + sh.x * cs, top + sh.y * cs), Size(sh.w * cs, sh.h * cs),
            style = if (sh.filled) androidx.compose.ui.graphics.drawscope.Fill else Stroke(stroke),
        )
    }
}

/** Маленькая картинка знака для палитры и пояснений. Широкий знак (коса) рисуется во всю ширину. */
@Composable
fun SymbolPicture(s: ChartSymbol, bg: Color, ink: Color, cell: Dp = 36.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(cell * s.width, cell)) {
        drawRect(bg)
        drawRect(ink.copy(alpha = 0.4f), style = Stroke(1f))
        drawChartSymbol(s, 0f, 0f, size.height, ink)
    }
}
