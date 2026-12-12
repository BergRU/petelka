// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.ScarfInput
import io.github.bergru.petelka.engine.knit.ScarfPlan
import io.github.bergru.petelka.engine.knit.ScarfSnood
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class ScarfSnoodTest {
    private val g = Gauge(20.0, 28.0)
    private val scarf = ScarfInput(g, ScarfSnood.Kind.SCARF, 20.0, 150.0, 8, 1, 3, 2.0)

    private fun ok(i: ScarfInput): ScarfPlan = when (val r = ScarfSnood.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт: ${r.errors}")
    }

    private fun assertConsistent(p: ScarfPlan) {
        assertEquals(p.totalRows, p.bodyRows + 2 * p.edgeRows)
        assertEquals(0, p.edgeRows % 2, "кайма — парами рядов")
        assertEquals(p.repeats * p.input.repeat + p.extra + 2 * p.border, p.stitches, "петли = n×раппорт + добавочные + кромка")
        val r = ScarfSnood.result(p)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        assertTrue(r.fabricAreaCm2!! > 0)
    }

    @Test
    fun `шарф считается как вручную`() {
        val p = ok(scarf)
        // ширина 20 см × 2 п/см = 40; минус 1 добавочная и 2×3 кромки = 33; 33 / 8 = 4,1 → 4 раппорта
        // петель: 4×8 + 1 + 6 = 39 (19,5 см)
        assertEquals(4, p.repeats)
        assertEquals(39, p.stitches)
        assertEquals(420, p.totalRows)   // 150 см × 2,8
        assertEquals(6, p.edgeRows)      // 2 см × 2,8 = 5,6 → 6
        assertEquals(408, p.bodyRows)
        assertConsistent(p)
    }

    @Test
    fun `снуд по кругу считается как вручную`() {
        val p = ok(ScarfInput(g, ScarfSnood.Kind.SNOOD, 25.0, 60.0, 8, 5, 3, 2.0))
        // окружность 60 см × 2 п/см = 120 = 15 раппортов по 8; кромка и добавочные у снуда не учитываются
        assertEquals(120, p.stitches)
        assertEquals(15, p.repeats)
        assertEquals(70, p.totalRows)    // 25 см × 2,8
        assertEquals(58, p.bodyRows)
        assertConsistent(p)
    }

    @Test
    fun `все пресеты и виды сходятся при разных плотностях`() {
        for (gauge in listOf(Gauge(10.0, 14.0), Gauge(20.0, 28.0), Gauge(32.0, 44.0)))
            for (preset in ScarfSnood.presets) for (repeat in listOf(1, 4, 12)) for (extra in listOf(0, 3)) {
                val v = preset.values
                val kind = ScarfSnood.Kind.valueOf(v.getValue(ScarfSnood.KIND))
                val i = ScarfInput(gauge, kind, v.getValue(ScarfSnood.WIDTH).toDouble(), v.getValue(ScarfSnood.LENGTH).toDouble(), repeat, extra, 3, 2.5)
                assertConsistent(ok(i))
            }
    }

    @Test
    fun `без каймы и кромки`() {
        val p = ok(scarf.copy(border = 0, edgeCm = 0.0, extra = 0, repeat = 1))
        assertEquals(0, p.edgeRows)
        assertEquals(40, p.stitches)
        assertEquals(p.totalRows, p.bodyRows)
    }

    @Test
    fun `ошибки ввода`() {
        val narrow = ScarfSnood.calculate(ScarfSnood.example + (ScarfSnood.WIDTH to "4") + (ScarfSnood.BORDER to "12") + (ScarfSnood.EXTRA to "20"))
        assertTrue(narrow is Calc.Invalid && ScarfSnood.WIDTH in narrow.errors)
        val fat = ScarfSnood.calculate(ScarfSnood.example + (ScarfSnood.KIND to "SNOOD") + (ScarfSnood.WIDTH to "5") + (ScarfSnood.EDGE to "10"))
        assertTrue(fat is Calc.Invalid && ScarfSnood.EDGE in fat.errors)
        val frac = ScarfSnood.calculate(ScarfSnood.example + (ScarfSnood.REPEAT to "2,5"))
        assertTrue(frac is Calc.Invalid && ScarfSnood.REPEAT in frac.errors)
        val empty = ScarfSnood.calculate(ScarfSnood.example - ScarfSnood.LENGTH)
        assertTrue(empty is Calc.Invalid && ScarfSnood.LENGTH in empty.errors)
    }

    @Test
    fun `снуд - круги, кромка скрыта, нулей в тексте нет`() {
        val edgeFields = listOf(ScarfSnood.EXTRA, ScarfSnood.BORDER).map { id -> ScarfSnood.inputs.first { it.id == id } }
        val snoodForm = ScarfSnood.example + (ScarfSnood.KIND to "SNOOD")
        assertTrue(edgeFields.all { !it.isVisible(snoodForm, ScarfSnood.inputs) })
        assertTrue(edgeFields.all { it.isVisible(ScarfSnood.example, ScarfSnood.inputs) })
        val r = (ScarfSnood.calculate(snoodForm - ScarfSnood.EXTRA - ScarfSnood.BORDER) as Calc.Ok).value
        assertTrue("кругов" in r.summary && "рядов" !in r.summary, r.summary)
        assertTrue(r.steps.none { Regex("(^|\\s)ряд(а|ов)?([\\s.,:;)]|$)").containsMatchIn(it.text) }, "в снуде только круги")
        val flat = (ScarfSnood.calculate(ScarfSnood.example + (ScarfSnood.BORDER to "0") + (ScarfSnood.EXTRA to "0") + (ScarfSnood.EDGE to "0")) as Calc.Ok).value
        assertTrue(flat.summary.contains("только узор"), flat.summary)
        val body = flat.steps.joinToString(" ") { it.text }
        assertTrue(!Regex("(^|\\s)0 (петел|добавоч|кромоч)").containsMatchIn(body), body)
        assertTrue("изнаночные" in body)
    }
}
