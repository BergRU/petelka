// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.chart

import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.stitchesWord

/** Описание одного ряда словами. [row] — номер ряда снизу (с 1). */
data class RowText(val row: Int, val title: String, val text: String)

/** Описание всей схемы: вступление, ряды и замечания. */
data class ChartDescription(val intro: String, val rows: List<RowText>, val notes: List<String>)

/** Сколько раз раппорт (повторяющаяся часть) укладывается в ширину изделия и сколько петель остаётся. */
data class RepeatInfo(val times: Int, val remainder: Int)

/** Описание схемы словами: ряды читаются так, как их вяжут руки. */
object ChartText {
    private class Token(val symbol: ChartSymbol, val color: Int, val cells: Int)

    fun repeatInfo(chartWidth: Int, fabricWidth: Int): RepeatInfo =
        RepeatInfo(fabricWidth / chartWidth, fabricWidth % chartWidth)

    /** Знаки ряда в порядке вязания: коса считается одним знаком. */
    private fun tokens(chart: Chart, y: Int): List<Token> {
        val list = mutableListOf<Token>()
        var x = 0
        while (x < chart.width) {
            val c = chart.cell(x, y)
            val s = ChartSymbols[c.symbol]
            if (s == null || c.symbol == ChartSymbols.CONT) { x++; continue }
            val w = if (x + s.width <= chart.width) s.width else 1
            list += Token(s, c.color, w)
            x += w
        }
        return if (chart.readsRightToLeft(y)) list.reversed() else list
    }

    private fun phrase(t: Token, ws: Boolean, n: Int): String = (if (ws) t.symbol.ws else t.symbol.rs).of(n)

    private fun runs(tokens: List<Token>): List<Pair<Token, Int>> {
        val out = mutableListOf<Pair<Token, Int>>()
        for (t in tokens) {
            val last = out.lastOrNull()
            if (last != null && last.first.symbol.id == t.symbol.id) out[out.lastIndex] = last.first to last.second + 1
            else out += t to 1
        }
        return out
    }

    private fun plain(tokens: List<Token>, ws: Boolean): String =
        runs(tokens).joinToString(", ") { (t, n) -> phrase(t, ws, n) }

    private fun colored(tokens: List<Token>, ws: Boolean): String {
        val groups = mutableListOf<MutableList<Token>>()
        for (t in tokens) {
            if (groups.isNotEmpty() && groups.last().first().color == t.color) groups.last() += t else groups += mutableListOf(t)
        }
        return groups.joinToString(", ") { g ->
            val name = "цветом ${Chart.colorName(g.first().color)}"
            val r = runs(g)
            val only = r.singleOrNull()
            when {
                only != null && only.first.symbol.id == "k" && !ws -> "${stitchesWord(only.second)} $name"
                only != null -> "${phrase(only.first, ws, only.second)} $name"
                else -> "(${plain(g, ws)}) $name"
            }
        }
    }

    /** Конец предложения: после сокращения («изн.») вторую точку не ставим. */
    private fun end(s: String) = if (s.endsWith(".")) s else "$s."

    private fun body(chart: Chart, tokens: List<Token>, ws: Boolean): String =
        if (chart.isJacquard) colored(tokens, ws) else plain(tokens, ws)

    /** Вступление: как читать схему. */
    fun intro(chart: Chart): String = buildString {
        append("Ряд 1 — самый нижний. ")
        if (chart.mode == Mode.ROUND) {
            append("Вяжете по кругу, поэтому все ряды читаются справа налево.")
        } else {
            append("Вяжете поворотными рядами: нечётные ряды читаются справа налево, чётные — слева направо. ")
            if (chart.technique == Technique.KNIT) {
                append("Чётные ряды изнаночные, и знаки на них читаются «с изнанки»: лицевая петля вяжется изнаночной, и наоборот.")
            } else {
                append("Знаки читаются так же, как нарисованы. Цепочки подъёма в начале ряда добавьте сами.")
            }
        }
    }

    /** Один ряд. [y] — с 0. [fabricWidth] — сколько петель в ряду изделия, если нужно повторять раппорт. */
    fun describeRow(chart: Chart, y: Int, fabricWidth: Int? = null): RowText {
        val ws = chart.isWrongSide(y)
        val toks = tokens(chart, y)
        val dir = if (chart.readsRightToLeft(y)) "справа налево" else "слева направо"
        val title = when {
            chart.mode == Mode.ROUND -> "Ряд ${y + 1} ($dir)"
            ws -> "Ряд ${y + 1} (изнаночный, $dir)"
            else -> "Ряд ${y + 1} (лицевой, $dir)"
        }
        val main = body(chart, toks, ws)
        val rep = fabricWidth?.takeIf { it > 0 }?.let { repeatInfo(chart.width, it) }
        val text = when {
            rep == null || rep.times < 1 || (rep.times == 1 && rep.remainder == 0) -> end(main)
            else -> {
                val times = "Повторить ${rep.times} ${plural(rep.times, "раз", "раза", "раз")}: $main"
                if (rep.remainder > 0) {
                    // Повторы считаются от правого края (петля 1). Остаток — начало раппорта, то есть его правые клетки:
                    // при чтении справа налево он идёт после повторов, при чтении слева направо — перед ними.
                    var cells = 0
                    val ordered = if (chart.readsRightToLeft(y)) toks else toks.asReversed()
                    val taken = ordered.takeWhile { t -> (cells + t.cells <= rep.remainder).also { if (it) cells += t.cells } }
                    if (taken.isEmpty()) end(times) else {
                        val part = if (chart.readsRightToLeft(y)) taken else taken.asReversed()
                        val rest = end(body(chart, part, ws))
                        if (chart.readsRightToLeft(y)) "${end(times)} Затем ещё ${stitchesWord(cells)}: $rest"
                        else "Сначала ${stitchesWord(cells)}: $rest Затем ${end(times.replaceFirstChar { it.lowercase() })}"
                    }
                } else end(times)
            }
        }
        return RowText(y + 1, title, text)
    }

    /** Замечания про раппорт и ширину изделия. */
    fun repeatNotes(chart: Chart, fabricWidth: Int?): List<String> {
        if (fabricWidth == null || fabricWidth <= 0) return emptyList()
        val rep = repeatInfo(chart.width, fabricWidth)
        val notes = mutableListOf<String>()
        if (rep.times < 1) {
            notes += "Раппорт (${stitchesWord(chart.width)}) шире изделия (${stitchesWord(fabricWidth)}): целиком он не поместится."
        } else if (rep.remainder > 0) {
            if (chart.mode == Mode.ROUND) {
                notes += "По кругу число петель должно делиться на ширину схемы (${chart.width}). " +
                    "Сейчас $fabricWidth: раппорт повторится ${rep.times} ${plural(rep.times, "раз", "раза", "раз")} и останется ${stitchesWord(rep.remainder)}. " +
                    "Добавьте или уберите петли."
            } else {
                notes += "Раппорт повторится ${rep.times} ${plural(rep.times, "раз", "раза", "раз")}, ещё останется ${stitchesWord(rep.remainder)}: " +
                    "их довяжите с начала ряда."
            }
        }
        return notes
    }

    /** Описание всех рядов; [fabricWidth] — ширина изделия в петлях для повтора раппорта (или null). */
    fun describe(chart: Chart, fabricWidth: Int? = null): ChartDescription = ChartDescription(
        intro = intro(chart),
        rows = (0 until chart.height).map { describeRow(chart, it, fabricWidth) },
        notes = repeatNotes(chart, fabricWidth),
    )
}
