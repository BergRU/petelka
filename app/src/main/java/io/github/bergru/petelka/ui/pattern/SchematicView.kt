// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.pattern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Schematic

/**
 * Деталь выкройки в настоящих пропорциях. Размерные линии высоты — шкалой справа,
 * ширины — под деталью. Цвета частей — по [io.github.bergru.petelka.engine.Region.tone].
 */
@Composable
fun SchematicView(s: Schematic, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val label = TextStyle(fontSize = 13.sp, color = colors.onSurface)
    val pts = s.regions.flatMap { it.outline }
    val minX = pts.minOf { it.x }
    val maxX = pts.maxOf { it.x }
    val minY = pts.minOf { it.y }
    val maxY = pts.maxOf { it.y }
    val wCm = (maxX - minX).coerceAtLeast(1.0)
    val hCm = (maxY - minY).coerceAtLeast(1.0)
    val widthDims = s.dims.filter { it.axis == Axis.WIDTH }
    val heightDims = s.dims.filter { it.axis == Axis.HEIGHT }
    val ratio = ((wCm * 1.6) / (hCm * 1.15)).toFloat().coerceIn(0.5f, 2.2f)

    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(ratio)) {
            val rightW = if (heightDims.isEmpty()) 0f else size.width * 0.36f
            val bottomH = 22f * widthDims.size + if (widthDims.isEmpty()) 4f else 10f
            val drawW = size.width - rightW - 8f
            val drawH = size.height - bottomH - 8f
            val scale = minOf(drawW / wCm.toFloat(), drawH / hCm.toFloat())
            val ox = 4f + (drawW - wCm.toFloat() * scale) / 2
            val baseY = 4f + drawH
            fun px(x: Double) = ox + ((x - minX) * scale).toFloat()
            fun py(y: Double) = baseY - ((y - minY) * scale).toFloat()
            val fills = listOf(colors.primaryContainer, colors.secondaryContainer, colors.primaryContainer.copy(alpha = 0.55f))

            for (region in s.regions) {
                val path = Path()
                region.outline.forEachIndexed { i, p -> if (i == 0) path.moveTo(px(p.x), py(p.y)) else path.lineTo(px(p.x), py(p.y)) }
                path.close()
                drawPath(path, fills[region.tone.coerceIn(0, 2)])
                drawPath(path, colors.primary, style = Stroke(width = 2f))
            }

            // Шкала высот справа
            val scaleX = px(maxX) + 10f
            for (d in heightDims) {
                val y0 = py(d.from)
                val y1 = py(d.to)
                drawLine(colors.outline, Offset(scaleX, y0), Offset(scaleX, y1), 2f)
                drawLine(colors.outline, Offset(scaleX - 5f, y0), Offset(scaleX + 5f, y0), 2f)
                drawLine(colors.outline, Offset(scaleX - 5f, y1), Offset(scaleX + 5f, y1), 2f)
                val layout = measurer.measure(d.text.replace(" · ", "\n"), label, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (size.width - scaleX - 12f).toInt().coerceAtLeast(40)))
                val mid = (y0 + y1) / 2 - layout.size.height / 2f
                drawText(layout, topLeft = Offset(scaleX + 10f, mid.coerceIn(0f, size.height - layout.size.height)))
            }
            // Ширины снизу
            widthDims.forEachIndexed { i, d ->
                val y = baseY + 10f + i * 22f
                val x0 = px(d.from)
                val x1 = px(d.to)
                drawLine(colors.outline, Offset(x0, y), Offset(x1, y), 2f)
                val layout = measurer.measure(d.text, label)
                val tx = ((x0 + x1) / 2 - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
                drawText(layout, topLeft = Offset(tx, y - layout.size.height - 1f))
            }
        }
        s.caption?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
