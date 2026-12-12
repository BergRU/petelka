// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.Blanket
import io.github.bergru.petelka.engine.knit.BlanketInput
import io.github.bergru.petelka.engine.knit.BlanketPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class BlanketTest {
    private val g = Gauge(20.0, 28.0)
    private val whole = BlanketInput(g, Blanket.Mode.WHOLE, 100.0, 140.0, 4.0, 8, 1, 4)

    private fun ok(i: BlanketInput): BlanketPlan = when (val r = Blanket.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт: ${r.errors}")
    }

    private fun assertSteps(p: BlanketPlan) {
        val r = Blanket.result(p)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        assertTrue(r.fabricAreaCm2!! > 0)
    }

    @Test
    fun `плед целиком считается как вручную`() {
        val p = ok(whole)
        // 100 см × 2 п/см = 200; кайма 4 см = 8 петель с каждой стороны; (200 − 1 − 16) / 8 = 22,9 → 23 раппорта
        // петель: 23×8 + 1 + 16 = 201 (100,5 см)
        assertEquals(8, p.borderStitches)
        assertEquals(23, p.repeats)
        assertEquals(201, p.stitches)
        assertEquals(392, p.totalRows)   // 140 см × 2,8
        assertEquals(12, p.edgeRows)     // 4 см × 2,8 = 11,2 → 11 → чётное 12
        assertEquals(368, p.bodyRows)
        assertEquals(p.stitches, p.repeats * 8 + 1 + 2 * p.borderStitches)
        assertEquals(p.totalRows, p.bodyRows + 2 * p.edgeRows)
        assertSteps(p)
    }

    @Test
    fun `много петель - предупреждение и совет вязать полосами`() {
        val big = whole.copy(widthCm = 200.0, lengthCm = 220.0)
        val r = Blanket.result(ok(big))
        assertTrue(r.notes.any { "Полосами" in it }, "совет вязать полосами")
        val small = Blanket.result(ok(whole))
        assertTrue(small.notes.none { "Полосами" in it })
    }

    @Test
    fun `полосы - петли на полосу, сшивание и кайма`() {
        val p = ok(whole.copy(mode = Blanket.Mode.STRIPS))
        // внутри каймы 92×132 см; на полосу (184 + 4) / 4 − 2 − 1 = 44 → 5,5 → 6 раппортов; 6×8 + 1 + 2 = 51
        assertEquals(6, p.repeats)
        assertEquals(51, p.stitches)
        assertEquals(370, p.totalRows)   // 132 см × 2,8 = 369,6
        // сшитая ширина 4×51 − 4 = 200 петель (шов съедает по петле на шов: N петель на N полос с краями)
        // по длине: 370 рядов × 2 п/см ÷ 2,8 р/см = 264 петли на сторону; кайма: 2×200 + 2×264 = 928
        assertEquals(200, p.pickWidth)
        assertEquals(264, p.pickSide)
        assertEquals(928, p.pickUp)
        assertEquals(928 + 4 * 12, p.borderFinal)   // 4 угла × 2 накида в каждом из 6 лицевых кругов
        assertSteps(p)
    }

    @Test
    fun `пресеты и режимы сходятся при разных плотностях`() {
        for (gauge in listOf(Gauge(10.0, 14.0), Gauge(20.0, 28.0), Gauge(28.0, 40.0)))
            for (preset in Blanket.presets) for (mode in Blanket.Mode.entries) for (rep in listOf(1, 6)) {
                val v = preset.values
                val i = BlanketInput(
                    gauge, mode, v.getValue(Blanket.WIDTH).toDouble(), v.getValue(Blanket.LENGTH).toDouble(),
                    v.getValue(Blanket.BORDER).toDouble(), rep, 0, 5,
                )
                val p = ok(i)
                assertSteps(p)
                if (mode == Blanket.Mode.WHOLE) assertEquals(p.totalRows, p.bodyRows + 2 * p.edgeRows)
                assertEquals(0, p.edgeRows % 2)
                val seam = if (mode == Blanket.Mode.WHOLE) 0 else 2
                assertEquals(0, (p.stitches - 2 * p.borderStitches - seam) % rep)
            }
    }

    @Test
    fun `без каймы`() {
        val p = ok(whole.copy(borderCm = 0.0, extra = 0, repeat = 1))
        assertEquals(0, p.edgeRows)
        assertEquals(0, p.borderStitches)
        assertEquals(200, p.stitches)
    }

    @Test
    fun `ошибки ввода`() {
        val b = Blanket.calculate(Blanket.example + (Blanket.WIDTH to "30") + (Blanket.BORDER to "15") + (Blanket.MODE to "STRIPS"))
        assertTrue(b is Calc.Invalid && Blanket.BORDER in b.errors)
        val s = Blanket.calculate(
            Blanket.example + (Blanket.WIDTH to "30") + (Blanket.STRIPS to "20") + (Blanket.MODE to "STRIPS") +
                (Blanket.BORDER to "0") + (Blanket.REPEAT to "20")
        )
        assertTrue(s is Calc.Invalid && Blanket.STRIPS in s.errors)
        val n = Blanket.calculate(Blanket.example + (Blanket.STRIPS to "1") + (Blanket.MODE to "STRIPS"))
        assertTrue(n is Calc.Invalid && Blanket.STRIPS in n.errors)
        val e = Blanket.calculate(Blanket.example - Blanket.WIDTH)
        assertTrue(e is Calc.Invalid && Blanket.WIDTH in e.errors)
    }

    @Test
    fun `число полос видно только в режиме полосами и тексты без нулей`() {
        val strips = Blanket.inputs.first { it.id == Blanket.STRIPS }
        assertTrue(!strips.isVisible(Blanket.example, Blanket.inputs))
        assertTrue(strips.isVisible(Blanket.example + (Blanket.MODE to "STRIPS"), Blanket.inputs))
        val whole = Blanket.calculate((Blanket.example - Blanket.STRIPS) + (Blanket.BORDER to "0") + (Blanket.EXTRA to "0"))
        val r = (whole as Calc.Ok).value
        assertTrue(r.summary.contains("только узор"), r.summary)
        val text = r.steps.joinToString(" ") { it.text }
        assertTrue(!Regex("(^|\\s)0 (петел|добавоч|платоч|кромоч)").containsMatchIn(text), text)
        val st = (Blanket.calculate(Blanket.example + (Blanket.MODE to "STRIPS")) as Calc.Ok).value
        assertTrue(st.steps.any { "4 одинаковые полосы" in it.text })
        val border = st.steps.first { it.title == "Кайма вокруг" }.text
        assertTrue("угловая петля" in border && "изнаночной" in border && "дырочками" in border)
    }
}
