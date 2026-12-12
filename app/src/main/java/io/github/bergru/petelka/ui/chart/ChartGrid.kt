// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.chart.Chart
import io.github.bergru.petelka.engine.chart.ChartSymbols
import kotlin.math.abs
import kotlin.math.floor

/**
 * Сетка схемы: масштаб щипком двумя пальцами, прокрутка двумя пальцами (или одним в режиме «Двигать»),
 * рисование одним пальцем: касание и протягивание. Нажатие на номер ряда слева отмечает ряд.
 *
 * Сетка ничего не меняет сама: клетки сообщаются через [onCell], номера рядов — через [onRow].
 * [onGestureStart] вызывается перед первым изменением жеста — туда ставится запоминание для «Отменить».
 */
@Composable
fun ChartGrid(
    chart: Chart,
    markedRow: Int,
    moveMode: Boolean,
    onGestureStart: () -> Unit,
    onCell: (x: Int, y: Int) -> Unit,
    onRow: (row: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val base = with(density) { 36.dp.toPx() }
    val gutterL = with(density) { 34.dp.toPx() }
    val gutterT = with(density) { 24.dp.toPx() }
    // масштаб и сдвиг переживают поворот экрана
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var offset by rememberSaveable(stateSaver = OffsetSaver) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var fitted by rememberSaveable { mutableStateOf(false) }
    val chartNow by rememberUpdatedState(chart)
    val moveNow by rememberUpdatedState(moveMode)
    val onCellNow by rememberUpdatedState(onCell)
    val onRowNow by rememberUpdatedState(onRow)
    val onStartNow by rememberUpdatedState(onGestureStart)

    // Сразу после открытия вмещаем схему по ширине экрана (но не слишком мелко и не слишком крупно).
    LaunchedEffect(size, chart.width) {
        if (size.width > 0 && !fitted) {
            zoom = ((size.width - gutterL) / (chart.width * base)).coerceIn(0.4f, 1.3f)
            fitted = true
        }
    }

    val gridLine = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
    val mark = MaterialTheme.colorScheme.primary
    val labelColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val gutterBg = MaterialTheme.colorScheme.surfaceVariant
    val paper = MaterialTheme.colorScheme.surface

    fun clampOffset(o: Offset, z: Float): Offset {
        val cs = base * z
        val gridW = chartNow.width * cs
        val gridH = chartNow.height * cs
        val viewW = size.width - gutterL
        val viewH = size.height - gutterT
        val x = if (gridW <= viewW) 0f else o.x.coerceIn(viewW - gridW, 0f)
        val y = if (gridH <= viewH) 0f else o.y.coerceIn(viewH - gridH, 0f)
        return Offset(x, y)
    }

    // после уменьшения схемы или поворота экрана сдвиг не должен уводить сетку за край
    LaunchedEffect(chart.width, chart.height, size) {
        if (size.width > 0) offset = clampOffset(offset, zoom)
    }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var multi = false
                    var applied = false
                    var lastCell: Pair<Int, Int>? = null
                    var rowTapped = false
                    val slop = viewConfiguration.touchSlop

                    fun cellAt(p: Offset): Pair<Int, Int>? {
                        val cs = base * zoom
                        val cx = floor((p.x - gutterL - offset.x) / cs).toInt()
                        val r = floor((p.y - gutterT - offset.y) / cs).toInt()
                        val ch = chartNow
                        if (p.x < gutterL || p.y < gutterT) return null
                        if (cx !in 0 until ch.width || r !in 0 until ch.height) return null
                        return cx to (ch.height - 1 - r)
                    }

                    fun apply(p: Offset) {
                        if (p.x < gutterL && p.y >= gutterT) {
                            // номер ряда: отметка меняется один раз за жест, чтобы не мигала
                            if (!rowTapped) {
                                val cs = base * zoom
                                val r = floor((p.y - gutterT - offset.y) / cs).toInt()
                                if (r in 0 until chartNow.height) onRowNow(chartNow.height - r)
                                rowTapped = true
                            }
                            applied = true
                            return
                        }
                        val c = cellAt(p) ?: return
                        if (!applied) onStartNow()
                        applied = true
                        val prev = lastCell
                        if (c != prev) {
                            lastCell = c
                            // клетки между двумя событиями протяжки тоже закрашиваются: быстрый палец не оставляет дыр
                            if (prev == null) onCellNow(c.first, c.second)
                            else lineCells(prev.first, prev.second, c.first, c.second).forEach { onCellNow(it.first, it.second) }
                        }
                    }

                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2) {
                            multi = true
                            val z = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid()
                            val newZoom = (zoom * z).coerceIn(0.3f, 4f)
                            val k = newZoom / zoom
                            // масштаб вокруг центра между пальцами
                            val anchored = (offset - (centroid - Offset(gutterL, gutterT))) * k + (centroid - Offset(gutterL, gutterT))
                            zoom = newZoom
                            offset = clampOffset(anchored + pan, newZoom)
                            event.changes.forEach { it.consume() }
                        } else if (!multi) {
                            val ch = event.changes.first()
                            if (moveNow) {
                                offset = clampOffset(offset + ch.positionChange(), zoom)
                                ch.consume()
                            } else {
                                val moved = (ch.position - down.position).let { abs(it.x) > slop || abs(it.y) > slop }
                                if (!applied && (moved || !ch.pressed)) {
                                    apply(down.position)
                                    if (moved) apply(ch.position)
                                } else if (applied) {
                                    apply(ch.position)
                                }
                                ch.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        drawRect(paper)
        val cs = base * zoom
        val ox = gutterL + offset.x
        val oy = gutterT + offset.y
        val ch = chart
        clipRect(left = gutterL, top = gutterT) {
            // отметка ряда — под клетками, чтобы знаки были видны
            for (y in 0 until ch.height) {
                val top = oy + (ch.height - 1 - y) * cs
                if (top > size.height || top + cs < gutterT) continue
                var x = 0
                while (x < ch.width) {
                    val cell = ch.cell(x, y)
                    val s = ChartSymbols[cell.symbol]
                    val span = if (s != null && s.width > 1 && x + s.width <= ch.width) s.width else 1
                    val left = ox + x * cs
                    if (left + span * cs >= gutterL && left <= size.width) {
                        val argb = ch.palette[cell.color.coerceIn(ch.palette.indices)]
                        drawRect(Color(argb), Offset(left, top), Size(span * cs, cs))
                        drawRect(gridLine, Offset(left, top), Size(span * cs, cs), style = Stroke(1f))
                        if (s != null) drawChartSymbol(s, left, top, cs, inkFor(argb))
                    }
                    x += span
                }
            }
            if (markedRow in 1..ch.height) {
                val top = oy + (ch.height - markedRow) * cs
                drawRect(mark.copy(alpha = 0.18f), Offset(ox, top), Size(ch.width * cs, cs))
                drawRect(mark, Offset(ox, top), Size(ch.width * cs, cs), style = Stroke(3f))
            }
        }
        // номера рядов (слева) и петель (сверху, справа налево)
        drawRect(gutterBg, Offset.Zero, Size(gutterL, size.height.toFloat()))
        drawRect(gutterBg, Offset.Zero, Size(size.width.toFloat(), gutterT))
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = (cs * 0.4f).coerceIn(18f, 38f)
        }
        val markPaint = android.graphics.Paint(paint).apply { color = mark.toArgb(); isFakeBoldText = true }
        val step = if (cs < 40f) 2 else 1
        for (y in 0 until ch.height) {
            val top = oy + (ch.height - 1 - y) * cs
            if (top + cs < gutterT || top > size.height) continue
            if ((y + 1) % step != 0 && y + 1 != markedRow) continue
            drawContext.canvas.nativeCanvas.drawText(
                "${y + 1}", gutterL / 2, top + cs / 2 + paint.textSize / 3, if (y + 1 == markedRow) markPaint else paint,
            )
        }
        for (x in 0 until ch.width) {
            val left = ox + x * cs
            if (left + cs < gutterL || left > size.width) continue
            if (ch.columnNumber(x) % step != 0) continue
            drawContext.canvas.nativeCanvas.drawText("${ch.columnNumber(x)}", left + cs / 2, gutterT * 0.72f, paint)
        }
    }
}

private val OffsetSaver = Saver<Offset, List<Float>>(save = { listOf(it.x, it.y) }, restore = { Offset(it[0], it[1]) })

/** Клетки по прямой от (x0, y0) к (x1, y1), без начальной и с конечной (Брезенхем). */
internal fun lineCells(x0: Int, y0: Int, x1: Int, y1: Int): List<Pair<Int, Int>> {
    val out = mutableListOf<Pair<Int, Int>>()
    var x = x0
    var y = y0
    val dx = abs(x1 - x0)
    val dy = -abs(y1 - y0)
    val sx = if (x0 < x1) 1 else -1
    val sy = if (y0 < y1) 1 else -1
    var err = dx + dy
    while (x != x1 || y != y1) {
        val e2 = 2 * err
        if (e2 >= dy) { err += dy; x += sx }
        if (e2 <= dx) { err += dx; y += sy }
        out += x to y
    }
    return out
}
