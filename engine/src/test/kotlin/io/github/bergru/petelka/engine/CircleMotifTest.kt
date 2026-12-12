// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.CircleMotif
import io.github.bergru.petelka.engine.crochet.CircleStitch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class CircleMotifTest {
    private fun run(vararg kv: Pair<String, String>): Calc<PatternResult> =
        CircleMotif.calculate(CircleMotif.defaults() + CircleMotif.example + mapOf(*kv))

    private fun ok(vararg kv: Pair<String, String>): PatternResult = when (val c = run(*kv)) {
        is Calc.Ok -> c.value
        is Calc.Invalid -> fail("ошибки: ${c.errors}")
    }

    private fun err(vararg kv: Pair<String, String>): Map<String, String> = when (val c = run(*kv)) {
        is Calc.Ok -> fail("ожидалась ошибка")
        is Calc.Invalid -> c.errors
    }

    /**
     * Разбор строки круга в последовательность: 'p' — простой столбик, 'i' — прибавка.
     * Понимает «N имя», «приб», «(N имя, приб) × K», «(приб) × K».
     */
    private fun expand(text: String, name: String): String {
        val token = Regex("""\((\d+) $name, приб\) × (\d+)|\(приб\) × (\d+)|(\d+) $name|приб""")
        val sb = StringBuilder()
        for (m in token.findAll(text)) {
            val g = m.groupValues
            when {
                g[1].isNotEmpty() -> repeat(g[2].toInt()) { repeat(g[1].toInt()) { sb.append('p') }; sb.append('i') }
                g[3].isNotEmpty() -> repeat(g[3].toInt()) { sb.append('i') }
                g[4].isNotEmpty() -> repeat(g[4].toInt()) { sb.append('p') }
                else -> sb.append('i')
            }
        }
        return sb.toString()
    }

    /** Промежутки между соседними прибавками по кругу (с учётом стыка конца и начала). */
    private fun cyclicGaps(seq: String): List<Int> {
        val pos = seq.indices.filter { seq[it] == 'i' }
        return pos.indices.map { i ->
            val next = if (i + 1 < pos.size) pos[i + 1] else pos[0] + seq.length
            next - pos[i] - 1
        }
    }

    /**
     * Как на бумаге: сбн, образец 10 рядов в 10 см -> высота круга h = 1 см. Радиус после n кругов (n-0,5) h,
     * диаметр (2n-1) h: для 11 см n = 6 (2 x 6 - 1 = 11). Петель: 6, 12, 18, 24, 30, 36.
     * Круг 4: m = 2, сдвиг 1: 1 сбн, приб, (2 сбн, приб) x 5, 1 сбн = 1+1+15+1 = 18 петель предыдущего круга,
     * промежутки между прибавками: 2,2,2,2,2 и стык 1+1 = 2.
     */
    @Test
    fun `ручной расчёт подставки 11 см`() {
        val r = ok(CircleMotif.DIAMETER to "11", Inputs.ROWS to "10")
        assertEquals("Свяжите 6 кругов", r.headline)
        val rows = r.tables.single().rows
        assertEquals(listOf("6", "12", "18", "24", "30", "36"), rows.map { it.cells[2] })
        assertEquals("(приб) × 6", rows[1].cells[1])
        assertEquals("(1 сбн, приб) × 6", rows[2].cells[1])
        assertEquals("1 сбн, приб, (2 сбн, приб) × 5, 1 сбн", rows[3].cells[1])
    }

    @Test
    fun `петли круга равны предыдущим плюс прибавки и сдвиг есть`() {
        for (s in CircleStitch.entries) {
            val list = CircleMotif.rounds(s.base, 40)
            assertEquals(s.base, list[0].stitches)
            for (c in list.drop(1)) {
                assertEquals(c.previous + c.increases, c.stitches, "${s.name} круг ${c.round}")
                assertEquals(s.base, c.increases)
                assertEquals(c.round * s.base, c.stitches)
                assertEquals(list[c.round - 2].stitches, c.previous)
                assertTrue(c.shift in 0..c.plain)
                if (c.plain >= 2) assertTrue(c.shift > 0, "сдвиг с круга 4")
            }
        }
    }

    @Test
    fun `строка круга разбирается и промежутки между прибавками равны по всему кругу`() {
        for (s in CircleStitch.entries) {
            val list = CircleMotif.rounds(s.base, 60)
            for (c in list.drop(1)) {
                val seq = expand(CircleMotif.roundText(c, s.short), s.short)
                assertEquals(c.previous, seq.length, "${s.name} круг ${c.round}: «${CircleMotif.roundText(c, s.short)}»")
                assertEquals(c.increases, seq.count { it == 'i' })
                val gaps = cyclicGaps(seq)
                assertTrue(gaps.all { it == c.plain }, "${s.name} круг ${c.round}: промежутки $gaps, ожидалось ${c.plain}")
            }
        }
    }

    @Test
    fun `прибавки соседних кругов сдвинуты`() {
        // позиция первой прибавки (в долях круга) не совпадает у соседних кругов с 4-го
        val list = CircleMotif.rounds(6, 30)
        val firsts = list.drop(3).map { c ->
            val seq = expand(CircleMotif.roundText(c, "сбн"), "сбн")
            seq.indexOf('i').toDouble() / seq.length
        }
        assertTrue(firsts.zipWithNext().all { (a, b) -> a != b }, "первые прибавки $firsts")
    }

    @Test
    fun `кругов хватает на диаметр`() {
        for (d in listOf(10, 17, 30, 60, 100)) for (rows in listOf(8, 14, 20)) {
            val r = ok(CircleMotif.DIAMETER to "$d", Inputs.ROWS to "$rows", Inputs.STITCHES to "14")
            val n = r.tables.single().rows.size
            val h = 10.0 / rows
            val real = (2 * n - 1) * h
            assertTrue(real >= d - h - 1e-9 && real <= d + h + 1e-9, "диаметр $d, кругов $n")
        }
    }

    @Test
    fun `столбики дают 6 8 12 в первом круге`() {
        for ((s, k) in listOf("SC" to 6, "HDC" to 8, "DC" to 12)) {
            val rows = ok(CircleMotif.STITCH to s, CircleMotif.DIAMETER to "30").tables.single().rows
            assertEquals("$k", rows[0].cells[2])
            assertEquals("${2 * k}", rows[1].cells[2])
        }
    }

    @Test
    fun `пссн и ссн объясняют подъём и соединение`() {
        val hdc = ok(CircleMotif.STITCH to "HDC", CircleMotif.DIAMETER to "30")
        assertTrue(hdc.steps.any { "2 в. п. подъёма (не считаются)" in it.text && "сс" in it.text })
        val dc = ok(CircleMotif.STITCH to "DC", CircleMotif.DIAMETER to "30")
        assertTrue(dc.steps.any { "3 в. п. подъёма" in it.text && "первым ссн" in it.text })
        assertTrue(dc.steps.first().text.contains("Всего 12 ссн"))
        val sc = ok(CircleMotif.STITCH to "SC", CircleMotif.DIAMETER to "30")
        assertTrue(sc.steps.none { "в. п. подъёма" in it.text })
    }

    @Test
    fun `выкройка круг с размерными линиями`() {
        val s = ok().schematics.single()
        assertTrue(s.regions.single().outline.size >= 16)
        assertEquals(2, s.dims.size)
    }

    @Test
    fun `ошибки ввода`() {
        assertTrue(CircleMotif.DIAMETER in err(CircleMotif.DIAMETER to "3"))
        assertTrue(CircleMotif.DIAMETER in err(CircleMotif.DIAMETER to ""))
        assertTrue(GENERAL_ERROR in err(CircleMotif.DIAMETER to "200", Inputs.ROWS to "60"), "слишком много кругов")
        assertTrue(CircleMotif.DIAMETER in err(CircleMotif.DIAMETER to "5", Inputs.ROWS to "2"), "один круг — на поле диаметра")
    }
}
