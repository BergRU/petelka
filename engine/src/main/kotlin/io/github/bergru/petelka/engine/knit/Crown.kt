// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.splitEvenly

/** Строка макушки: [row] — номер ряда в изделии, [decreases] — сколько петель убавили, [left] — петель осталось. */
data class CrownLine(val row: Int, val decreases: Int, val left: Int) {
    fun perNeedle(): List<Int> = splitEvenly(left, 4)
}

/**
 * Общий расчёт макушки шапки по кругу. Формулы общие (убавки в каждом клине до одной петли);
 * функции возвращают таблицу рядов с абсолютными номерами, начиная с [firstRow].
 */
object Crown {
    /** Макушка клиньями не выше этой доли глубины: иначе шапка получится «колпаком». */
    const val MAX_SHARE = 0.5

    /** Сколько первых убавок идут через ряд; остальные — в каждом ряду. */
    fun wedgeSpaced(wedgeStitches: Int, depthRows: Int): Int {
        val decreaseRounds = wedgeStitches - 1
        val maxCrownRows = maxOf(decreaseRounds, (depthRows * MAX_SHARE).toInt())
        return minOf(decreaseRounds - 1, maxCrownRows - decreaseRounds)
    }

    /** Клинья: [wedges] убавок за ряд, первые [spaced] убавок — через ряд. Конец — по одной петле на клин. */
    fun wedges(firstRow: Int, stitches: Int, wedges: Int, spaced: Int): List<CrownLine> = buildList {
        val rounds = stitches / wedges - 1
        var left = stitches
        var row = firstRow
        for (i in 0 until rounds) {
            left -= wedges
            add(CrownLine(row++, wedges, left))
            if (i < spaced) add(CrownLine(row++, 0, left))
        }
    }

    /** Звёздочка: [rays] лучей, убавки в каждом ряду до одной петли на луч. */
    fun star(firstRow: Int, stitches: Int, rays: Int): List<CrownLine> = wedges(firstRow, stitches, rays, 0)

    /**
     * Быстрая стянутая макушка: круг «все петли по две вместе» (вдвое меньше), круг без убавок,
     * ещё два таких круга подряд. Было n петель — стало n/8. Нужна кратность 8.
     */
    fun cinch(firstRow: Int, stitches: Int): List<CrownLine> {
        require(stitches % 8 == 0) { "для стянутой макушки нужна кратность 8" }
        val a = stitches / 2
        val b = a / 2
        val c = b / 2
        return listOf(
            CrownLine(firstRow, stitches - a, a),
            CrownLine(firstRow + 1, 0, a),
            CrownLine(firstRow + 2, a - b, b),
            CrownLine(firstRow + 3, b - c, c),
        )
    }
}
