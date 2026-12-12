// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.hat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.hat.CuffHatPlan

/**
 * Выкройка шапки в настоящих пропорциях: ширина — шапка, сложенная пополам, высота — от набора до макушки.
 * Контур макушки строится по настоящей порядной схеме убавок, а не рисуется «на глаз».
 * Подписи справа — сантиметры и ряды каждой части, снизу — ширина и набор.
 */
@Composable
fun HatShape(plan: CuffHatPlan, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val label = TextStyle(fontSize = 13.sp, color = colors.onSurface)
    val flatWidthCm = plan.circumferenceCm / 2
    // Поле под подписи справа и снизу — доля от ширины рисунка
    val ratio = ((flatWidthCm * 1.55) / (plan.totalCm * 1.12)).toFloat().coerceIn(0.55f, 1.6f)

    Canvas(modifier.fillMaxWidth().aspectRatio(ratio)) {
        val labelsW = size.width * 0.34f
        val bottomH = size.height * 0.11f
        val drawW = size.width - labelsW
        val drawH = size.height - bottomH
        val scale = minOf(drawW / flatWidthCm.toFloat(), drawH / plan.totalCm.toFloat())
        val hatW = flatWidthCm.toFloat() * scale
        val left = (drawW - hatW) / 2
        val baseY = drawH
        val rowH = plan.totalCm.toFloat() * scale / plan.totalRows

        val profile = plan.widthProfile()
        fun halfAt(row: Int) = hatW / 2 * profile[row] / plan.castOn
        val cx = left + hatW / 2

        fun band(fromRow: Int, toRow: Int, color: Color) {
            if (toRow <= fromRow) return
            val path = Path()
            path.moveTo(cx - halfAt(fromRow), baseY - fromRow * rowH)
            for (r in fromRow..toRow) path.lineTo(cx - halfAt(r), baseY - r * rowH)
            for (r in toRow downTo fromRow) path.lineTo(cx + halfAt(r), baseY - r * rowH)
            path.close()
            drawPath(path, color)
        }

        val cuffTop = plan.cuffRows
        val bodyTop = plan.cuffRows + plan.bodyRows
        band(0, cuffTop, colors.secondaryContainer)
        band(cuffTop, bodyTop, colors.primaryContainer)
        band(bodyTop, plan.totalRows, colors.primaryContainer.copy(alpha = 0.65f))

        // Контур
        val outline = Path()
        outline.moveTo(cx - halfAt(0), baseY)
        for (r in 0..plan.totalRows) outline.lineTo(cx - halfAt(r), baseY - r * rowH)
        for (r in plan.totalRows downTo 0) outline.lineTo(cx + halfAt(r), baseY - r * rowH)
        outline.close()
        drawPath(outline, colors.primary, style = Stroke(width = 2.5f))

        // Границы частей и подписи справа
        val tickX = left + hatW + 8f
        fun divider(row: Int) = drawLine(
            colors.outline, Offset(left, baseY - row * rowH), Offset(left + hatW, baseY - row * rowH), 1.5f,
        )
        divider(cuffTop)
        if (plan.bodyRows > 0) divider(bodyTop)

        fun sideLabel(fromRow: Int, toRow: Int, title: String, rows: Int, cm: Double) {
            if (rows <= 0) return
            val mid = baseY - (fromRow + toRow) / 2f * rowH
            text(measurer, "$title\n${fmtCm(cm)} см · $rows р.", tickX, mid, label, centerY = true)
        }
        sideLabel(0, cuffTop, "отворот", plan.cuffRows, plan.cuffCm)
        sideLabel(cuffTop, bodyTop, "гладь", plan.bodyRows, plan.bodyCm)
        sideLabel(bodyTop, plan.totalRows, "макушка", plan.crownRows, plan.crownCm)

        text(
            measurer,
            "ширина ${fmtCm(flatWidthCm)} см (сложенная) · набор ${plan.castOn} п.",
            left, baseY + 6f, label, centerY = false,
        )
    }
}

private fun DrawScope.text(
    measurer: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, centerY: Boolean,
) {
    val layout = measurer.measure(s, style)
    val top = if (centerY) y - layout.size.height / 2f else y
    drawText(layout, topLeft = Offset(x, top.coerceAtLeast(0f)))
}
