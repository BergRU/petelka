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
     * Как на бумаге: сбн, образец 14 рядов в 10 см -> высота круга 10/14 = 0,714 см;
     * диаметр 10 см = 10 / (2 x 0,714) = 7 кругов. Петель: 6, 12, 18, 24, 30, 36, 42.
     * Круг 4: сдвиг 1, 1 сбн, (2 сбн, приб) x 5, 1 сбн, приб = 1 + 15 + 1 + 1 = 18 столбиков -> 24 петли.
     */
    @Test
    fun `ручной расчёт подставки 10 см`() {
        val r = ok(CircleMotif.DIAMETER to "10")
        assertEquals("Свяжите 7 кругов", r.headline)
        val rows = r.tables.single().rows
        assertEquals(listOf("6", "12", "18", "24", "30", "36", "42"), rows.map { it.cells[2] })
        assertEquals("(приб) × 6", rows[1].cells[1])
        assertEquals("(1 сбн, приб) × 6", rows[2].cells[1])
        assertEquals("1 сбн, (2 сбн, приб) × 5, 1 сбн, приб", rows[3].cells[1])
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
                if (c.plain > 0) {
                    val total = c.shift + (c.increases - 1) * (c.plain + 1) + (c.plain - c.shift) + 1
                    assertEquals(c.previous, total, "${s.name} круг ${c.round}")
                }
                assertTrue(c.shift in 0..c.plain)
                if (c.plain >= 2) assertTrue(c.shift > 0, "сдвиг с круга 4")
            }
        }
    }

    @Test
    fun `кругов хватает на диаметр`() {
        for (d in listOf(10, 17, 30, 60, 100)) for (rows in listOf(8, 14, 20)) {
            val r = ok(CircleMotif.DIAMETER to "$d", Inputs.ROWS to "$rows", Inputs.STITCHES to "14")
            val n = r.tables.single().rows.size
            val h = 10.0 / rows
            assertTrue(2 * n * h >= d - h - 1e-9 && 2 * n * h <= d + h + 1e-9, "диаметр $d, кругов $n")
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
        assertTrue(GENERAL_ERROR in err(CircleMotif.DIAMETER to "5", Inputs.ROWS to "2"), "один круг")
    }
}
