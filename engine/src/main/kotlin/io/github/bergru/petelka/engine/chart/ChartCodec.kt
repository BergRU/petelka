// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.chart

/**
 * Схема в одной короткой строке: «PCH1|K|F|10|4|FFF3E9DC,FFB4532F|k*8,p.1*2,...».
 * Поля: версия, техника, способ, ширина, высота, цвета (hex ARGB), клетки по рядам снизу вверх
 * (знак, «.номер цвета», «*повторов»). Разбор строгий: любая ошибка — null, приложение не падает.
 */
object ChartCodec {
    private const val MAGIC = "PCH1"
    private const val MAX_LENGTH = 400_000

    fun encode(chart: Chart): String {
        val sb = StringBuilder()
        sb.append(MAGIC).append('|').append(chart.technique.code).append('|').append(chart.mode.code).append('|')
        sb.append(chart.width).append('|').append(chart.height).append('|')
        sb.append(chart.palette.joinToString(",") { "%08X".format(it) }).append('|')
        var i = 0
        var first = true
        while (i < chart.cells.size) {
            val c = chart.cells[i]
            var n = 1
            while (i + n < chart.cells.size && chart.cells[i + n] == c) n++
            if (!first) sb.append(',')
            first = false
            sb.append(c.symbol)
            if (c.color != 0) sb.append('.').append(c.color)
            if (n > 1) sb.append('*').append(n)
            i += n
        }
        return sb.toString()
    }

    fun decode(text: String): Chart? {
        if (text.length > MAX_LENGTH) return null
        return try {
            val parts = text.split('|')
            if (parts.size != 7 || parts[0] != MAGIC) return null
            val technique = Technique.entries.firstOrNull { it.code.toString() == parts[1] } ?: return null
            val mode = Mode.entries.firstOrNull { it.code.toString() == parts[2] } ?: return null
            val w = parts[3].toInt()
            val h = parts[4].toInt()
            if (w !in 1..Chart.MAX_WIDTH || h !in 1..Chart.MAX_HEIGHT) return null
            val palette = parts[5].split(',').map { it.toLong(16).toInt() }
            if (palette.size !in 1..Chart.MAX_COLORS) return null
            val cells = ArrayList<Cell>(w * h)
            for (tok in parts[6].split(',')) {
                var rest = tok
                var n = 1
                val star = rest.indexOf('*')
                if (star >= 0) { n = rest.substring(star + 1).toInt(); rest = rest.substring(0, star) }
                var color = 0
                val dot = rest.indexOf('.')
                if (dot >= 0) { color = rest.substring(dot + 1).toInt(); rest = rest.substring(0, dot) }
                if (n < 1 || n > w * h - cells.size) return null
                if (color !in palette.indices) return null
                if (rest != ChartSymbols.CONT && ChartSymbols[rest] == null) return null
                repeat(n) { cells += Cell(rest, color) }
            }
            if (cells.size != w * h) return null
            Chart(technique, mode, w, h, palette, cells).normalized()
        } catch (e: RuntimeException) {
            null
        }
    }
}
