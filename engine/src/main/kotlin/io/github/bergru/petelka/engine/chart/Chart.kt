// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.chart

/** Одна клетка: знак ([ChartSymbol.id] или [ChartSymbols.CONT]) и номер цвета в палитре схемы. */
data class Cell(val symbol: String, val color: Int = 0)

/** Замечание к схеме. [row] — номер ряда снизу (с 1), [column] — номер петли справа (с 1) или null. */
data class ChartIssue(val row: Int, val column: Int?, val message: String, val isError: Boolean)

/**
 * Схема-сетка. Клетки лежат по рядам: сначала ряд 1 (нижний), в ряду — слева направо, как на экране.
 * Петли нумеруются справа налево (петля 1 — самая правая), как принято в схемах.
 * Все изменения возвращают новую схему, поэтому «отменить» — просто вернуть старую.
 */
data class Chart(
    val technique: Technique,
    val mode: Mode,
    val width: Int,
    val height: Int,
    val palette: List<Int>,
    val cells: List<Cell>,
) {
    init {
        require(width in 1..MAX_WIDTH) { "ширина схемы 1–$MAX_WIDTH" }
        require(height in 1..MAX_HEIGHT) { "высота схемы 1–$MAX_HEIGHT" }
        require(palette.size in 1..MAX_COLORS) { "цветов 1–$MAX_COLORS" }
        require(cells.size == width * height) { "число клеток не сходится с размером" }
    }

    fun cell(x: Int, y: Int): Cell = cells[y * width + x]

    private fun symbolAt(x: Int, y: Int): ChartSymbol? = ChartSymbols[cell(x, y).symbol]

    val defaultSymbol: ChartSymbol get() = ChartSymbols.default(technique)

    /** Ряд [y] (с 0) — изнаночный? Только при вязании поворотными рядами: чётные ряды. */
    fun isWrongSide(y: Int): Boolean = mode == Mode.FLAT && (y + 1) % 2 == 0

    /** Читается ли ряд справа налево. По кругу — всегда; туда и обратно — лицевые ряды. */
    fun readsRightToLeft(y: Int): Boolean = !isWrongSide(y)

    /** Номер петли справа (с 1) для клетки в столбце [x]. */
    fun columnNumber(x: Int): Int = width - x

    /** Столбец, где начинается коса, к которой принадлежит клетка, или null, если клетка не часть косы. */
    fun cableStart(x: Int, y: Int): Int? {
        val c = cell(x, y)
        if (c.symbol == ChartSymbols.CONT) {
            for (back in 1..MAX_SYMBOL_WIDTH) {
                val sx = x - back
                if (sx < 0) return null
                val s = symbolAt(sx, y)
                if (s != null && s.width > 1) return if (sx + s.width > x) sx else null
                if (cell(sx, y).symbol != ChartSymbols.CONT) return null
            }
            return null
        }
        val s = ChartSymbols[c.symbol]
        return if (s != null && s.width > 1) x else null
    }

    private fun mutable(): MutableList<Cell> = cells.toMutableList()

    private fun clearCable(list: MutableList<Cell>, x: Int, y: Int) {
        val start = cableStart(x, y) ?: return
        val s = symbolAt(start, y)!!
        val fill = Cell(defaultSymbol.id)
        for (i in 0 until s.width) list[y * width + start + i] = fill
    }

    /** Хватит ли места в ряду, чтобы поставить знак с левой клеткой в [x]. */
    fun fitsAt(x: Int, symbolId: String): Boolean {
        val s = ChartSymbols[symbolId] ?: return false
        return x in 0 until width && x + s.width <= width
    }

    /**
     * Поставить знак. Коса занимает 4 клетки; если она не помещается, схема не меняется.
     * Если под знаком была коса, она убирается целиком (иначе от неё останется обломок).
     */
    fun place(x: Int, y: Int, symbolId: String, color: Int = 0): Chart {
        val s = ChartSymbols[symbolId] ?: return this
        if (!ChartSymbols.fits(s, technique)) return this
        if (x !in 0 until width || y !in 0 until height) return this
        if (x + s.width > width) return this
        if (color !in palette.indices) return this
        val list = mutable()
        for (i in 0 until s.width) clearCable(list, x + i, y)
        list[y * width + x] = Cell(s.id, color)
        for (i in 1 until s.width) list[y * width + x + i] = Cell(ChartSymbols.CONT, color)
        return copy(cells = list)
    }

    /** Закрасить клетку (косу — целиком), знак не меняется. */
    fun paint(x: Int, y: Int, color: Int): Chart {
        if (x !in 0 until width || y !in 0 until height || color !in palette.indices) return this
        val start = cableStart(x, y)
        val list = mutable()
        if (start != null) {
            val s = symbolAt(start, y)!!
            for (i in 0 until s.width) list[y * width + start + i] = list[y * width + start + i].copy(color = color)
        } else {
            list[y * width + x] = list[y * width + x].copy(color = color)
        }
        return copy(cells = list)
    }

    /** Ластик: основной знак техники. */
    fun erase(x: Int, y: Int): Chart = place(x, y, defaultSymbol.id, cell(x, y).color.coerceIn(palette.indices))

    /**
     * Новый размер. Ряд 1 остаётся внизу, петля 1 — справа: так схема не «съезжает»
     * относительно того, что уже связано. Недостающие клетки заполняются основным знаком.
     */
    fun resized(newWidth: Int, newHeight: Int): Chart {
        val w = newWidth.coerceIn(1, MAX_WIDTH)
        val h = newHeight.coerceIn(1, MAX_HEIGHT)
        val fill = Cell(defaultSymbol.id)
        val out = ArrayList<Cell>(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val ox = x - (w - width)
            out += if (ox in 0 until width && y < height) cell(ox, y) else fill
        }
        return copy(width = w, height = h, cells = out).normalized()
    }

    /** Заменить технику: знаки, которых в новой технике нет, становятся основным знаком. */
    fun withTechnique(t: Technique): Chart {
        if (t == technique) return this
        val fill = Cell(ChartSymbols.default(t).id)
        val out = cells.map { c ->
            val s = ChartSymbols[c.symbol]
            if (s != null && ChartSymbols.fits(s, t)) c else if (c.symbol == ChartSymbols.CONT) c else fill.copy(color = c.color)
        }
        return copy(technique = t, cells = out).normalized()
    }

    fun withMode(m: Mode): Chart = copy(mode = m)

    /**
     * Новая палитра с пересчётом цветов клеток: [map] — для каждого старого номера цвета его новый номер.
     * Так удаление цвета не перекрашивает чужие клетки: остальные цвета просто сдвигаются.
     */
    fun withPalette(p: List<Int>, map: List<Int>): Chart {
        if (p.isEmpty() || p.size > MAX_COLORS) return this
        return copy(palette = p, cells = cells.map { c ->
            val n = map.getOrNull(c.color) ?: 0
            c.copy(color = if (n in p.indices) n else 0)
        })
    }

    /** Убрать цвет [index]: его клетки становятся цветом А (первым), остальные цвета сдвигаются. */
    fun withoutColor(index: Int): Chart {
        if (palette.size < 2 || index !in palette.indices) return this
        val map = palette.indices.map { if (it == index) 0 else if (it > index) it - 1 else it }
        return withPalette(palette.filterIndexed { i, _ -> i != index }, map)
    }

    /** Новая палитра без пересчёта. Клетки с исчезнувшим цветом получают первый. */
    fun withPalette(p: List<Int>): Chart {
        if (p.isEmpty() || p.size > MAX_COLORS) return this
        return copy(palette = p, cells = cells.map { if (it.color in p.indices) it else it.copy(color = 0) })
    }

    /** Чинит обломки кос: одинокие «продолжения» и начала без места. Целую схему не меняет. */
    fun normalized(): Chart {
        val fill = Cell(defaultSymbol.id)
        val out = cells.toMutableList()
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val c = out[y * width + x]
                val s = ChartSymbols[c.symbol]
                when {
                    c.symbol == ChartSymbols.CONT || s == null -> { out[y * width + x] = fill.copy(color = c.color); x++ }
                    s.width > 1 -> {
                        val whole = x + s.width <= width &&
                            (1 until s.width).all { out[y * width + x + it].symbol == ChartSymbols.CONT }
                        if (whole) x += s.width else { out[y * width + x] = fill.copy(color = c.color); x++ }
                    }
                    else -> x++
                }
            }
        }
        return copy(cells = out)
    }

    /** Какие цвета палитры реально встречаются. */
    fun usedColors(): List<Int> =
        cells.filter { it.symbol != ChartSymbols.CONT && it.symbol != ChartSymbols.NOSTITCH }.map { it.color }.distinct().sorted()

    /** Жаккард: в схеме больше одного цвета. */
    val isJacquard: Boolean get() = usedColors().size > 1

    /** Сколько петель ряд берёт из предыдущего и сколько даёт (по знакам). */
    fun rowBalance(y: Int): Pair<Int, Int> {
        var take = 0
        var give = 0
        for (x in 0 until width) {
            val s = symbolAt(x, y) ?: continue
            take += s.consumes
            give += s.produces
        }
        return take to give
    }

    /** Проверка схемы. Ошибки — схему нельзя связать; замечания — стоит перепроверить. */
    fun validate(): List<ChartIssue> {
        val issues = mutableListOf<ChartIssue>()
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val c = cell(x, y)
                val s = ChartSymbols[c.symbol]
                if (c.symbol == ChartSymbols.CONT) {
                    issues += ChartIssue(y + 1, columnNumber(x), "Клетка без начала косы. Поставьте косу заново или сотрите клетку.", true)
                    x++
                } else if (s == null) {
                    issues += ChartIssue(y + 1, columnNumber(x), "Незнакомый знак в клетке.", true)
                    x++
                } else {
                    if (!ChartSymbols.fits(s, technique)) {
                        issues += ChartIssue(y + 1, columnNumber(x), "Знак «${s.title}» не подходит к технике «${technique.title}».", true)
                    }
                    var step = 1
                    if (s.width > 1) {
                        val whole = x + s.width <= width &&
                            (1 until s.width).all { cell(x + it, y).symbol == ChartSymbols.CONT }
                        if (whole) step = s.width else {
                            issues += ChartIssue(
                                y + 1, columnNumber(x),
                                "«${s.title}» занимает ${s.width} клетки подряд и не помещается в ряд целиком. Сдвиньте её влево или увеличьте ширину схемы.",
                                true,
                            )
                        }
                    }
                    x += step
                }
            }
        }
        if (technique == Technique.KNIT) {
            for (y in 0 until height - 1) {
                val (_, give) = rowBalance(y)
                val (take, _) = rowBalance(y + 1)
                if (give != take) {
                    issues += ChartIssue(
                        y + 2, null,
                        "Ряд ${y + 1} даёт $give ${petli(give)}, а ряду ${y + 2} по схеме нужно $take. Проверьте накиды, убавки и клетки «нет петли».",
                        false,
                    )
                }
            }
        }
        return issues
    }

    private fun petli(n: Int) = io.github.bergru.petelka.engine.plural(n, "петлю", "петли", "петель")

    companion object {
        const val MAX_WIDTH = 100
        const val MAX_HEIGHT = 200
        const val MAX_COLORS = 8
        const val MAX_SYMBOL_WIDTH = 4

        /** Цвета по умолчанию: тёплые, различимые и на светлой, и на тёмной теме. */
        val DEFAULT_PALETTE: List<Int> = listOf(0xFFF3E9DC.toInt(), 0xFFB4532F.toInt())

        /** Имена цветов палитры: А, Б, В… */
        fun colorName(index: Int): String = "АБВГДЕЖЗ".getOrNull(index)?.toString() ?: "${index + 1}"

        fun blank(technique: Technique, mode: Mode, width: Int, height: Int, palette: List<Int> = DEFAULT_PALETTE.take(1)): Chart {
            val fill = Cell(ChartSymbols.default(technique).id)
            val w = width.coerceIn(1, MAX_WIDTH)
            val h = height.coerceIn(1, MAX_HEIGHT)
            return Chart(technique, mode, w, h, palette, List(w * h) { fill })
        }
    }
}
