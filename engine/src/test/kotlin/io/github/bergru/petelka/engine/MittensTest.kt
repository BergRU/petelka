// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.HAND_SIZES
import io.github.bergru.petelka.engine.knit.MittenInput
import io.github.bergru.petelka.engine.knit.MittenPlan
import io.github.bergru.petelka.engine.knit.Mittens
import io.github.bergru.petelka.engine.knit.Rib
import io.github.bergru.petelka.engine.knit.ThumbMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class MittensTest {
    private val g = Gauge(22.0, 30.0)
    private val womanM = MittenInput(g, palmCm = 19.0, handCm = 18.5, thumbCm = 6.5, cuffCm = 6.0)

    private fun ok(input: MittenInput): MittenPlan = when (val r = Mittens.plan(input)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun assertConsistent(p: MittenPlan) {
        assertEquals(0, p.stitches % 4)
        assertEquals(8, p.tip.finalStitches)
        assertEquals(p.stitches - 8, -p.tip.steps.sumOf { it.change }, "убавки верха сходятся")
        assertEquals(p.totalRows, p.tipStart - 1 + p.tip.rows)
        assertTrue(p.holdRow < p.tipStart, "палец раньше верха")
        assertEquals(0, p.thumbStitches % 2)
        assertTrue(p.thumbStitches >= 8)
        assertEquals(p.thumbRows, p.thumbPlain + p.thumbTip.rows)
        assertTrue(p.thumbTip.finalStitches in 4..7)
        if (p.input.method == ThumbMethod.GUSSET) {
            assertEquals(1 + 2 * p.increases, p.gussetStitches, "клин: 1 петля + 2 на каждую прибавку")
            assertEquals(p.thumbStitches, p.gussetStitches + 3)
            assertEquals(p.stitches + 2 * p.increases, p.stitchesAfter(p.holdRow - 1), "клин вырос до конца")
            assertEquals(p.stitches, p.stitchesAfter(p.holdRow), "после откладывания петель снова столько же")
            assertEquals(p.gussetStart + p.increases * p.every, p.holdRow)
        } else {
            assertEquals(p.thumbStitches, 2 * p.wasteStitches + 2)
            assertEquals(p.stitches, p.stitchesAfter(p.holdRow - 1))
        }
        val r = Mittens.result(p)
        assertTrue(r.fabricAreaCm2!! > 0)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        r.tables.forEach { t -> assertTrue(t.rows.mapNotNull { it.row }.zipWithNext().all { (a, b) -> b > a }) }
    }

    @Test
    fun `женская M с клином считается как вручную`() {
        val p = ok(womanM)
        // 19 см × 0,95 × 2,2 = 39,7 → кратное 4 = 40
        assertEquals(40, p.stitches)
        assertEquals(18, p.cuffRows)           // 6 × 3
        // кисть 18,5 + 1 = 19,5 см = 58,5 → 59 рядов; всего 77
        assertEquals(77, p.totalRows)
        // верх: (40 − 8) / 4 = 8 убавок, высота 22% окружности ≈ 4 см = 12 рядов → 4 через круг
        assertEquals(12, p.tip.rows)
        assertEquals(66, p.tipStart)
        // палец: 0,18 × 19 × 2,2 = 7,5 → 8 → 16 петель; клин 13 петель, 6 прибавок
        assertEquals(16, p.thumbStitches)
        assertEquals(13, p.gussetStitches)
        assertEquals(6, p.increases)
        // перед клином 12% от 18,5 см ≈ 7 рядов, клин с ряда 26; прибавка через 3 ряда, откладываем в ряду 44
        assertEquals(26, p.gussetStart)
        assertEquals(3, p.every)
        assertEquals(44, p.holdRow)
        assertConsistent(p)
    }

    @Test
    fun `прорезь на нитке`() {
        val p = ok(womanM.copy(method = ThumbMethod.WASTE))
        assertEquals(7, p.wasteStitches) // 16 / 2 − 1
        // нитка посередине высоты отверстия: начало 26 + половина от 16 рядов
        assertEquals(34, p.holdRow)
        assertConsistent(p)
    }

    @Test
    fun `все возрастные размеры обоими способами`() {
        for (h in HAND_SIZES) for (m in ThumbMethod.entries) for (rib in Rib.entries) {
            val cuff = if (h.palmCm < 14) 3.0 else 5.0
            when (val r = Mittens.plan(MittenInput(g, h.palmCm, h.lengthCm, h.thumbCm, cuff, rib, m))) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> fail("${h.title}/$m: ${r.errors}")
            }
        }
    }

    @Test
    fun `тонкая и толстая пряжа`() {
        for ((st, rw) in listOf(32.0 to 44.0, 28.0 to 38.0, 16.0 to 22.0, 14.0 to 20.0)) for (m in ThumbMethod.entries) {
            when (val r = Mittens.plan(MittenInput(Gauge(st, rw), 19.0, 18.5, 6.5, 6.0, method = m))) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> assertTrue(r.errors.keys.all { it == Mittens.HAND || it == Mittens.PALM }, "${r.errors}")
            }
        }
    }

    @Test
    fun `верх с ростом размера не начинается раньше`() {
        var prev = 0
        for (h in HAND_SIZES.drop(4)) {
            val p = ok(MittenInput(g, h.palmCm, h.lengthCm, h.thumbCm, 5.0))
            assertTrue(p.tipStart >= prev, "${h.title}: верх с ряда ${p.tipStart}, раньше было $prev")
            prev = p.tipStart
        }
    }

    @Test
    fun `клин не ломается на мужских размерах и толстой пряже`() {
        for (h in HAND_SIZES.takeLast(3)) for (gg in listOf(Gauge(22.0, 30.0), Gauge(14.0, 20.0), Gauge(30.0, 40.0))) {
            val p = ok(MittenInput(gg, h.palmCm, h.lengthCm, h.thumbCm, 6.0))
            assertTrue(p.every >= 1)
            assertConsistent(p)
        }
    }

    @Test
    fun `склонения и номера рядов в текстах`() {
        val bad = Regex("""(?<!последних )(\d+) (петель|петли|петля)""")
        for (m in ThumbMethod.entries) for (h in listOf(HAND_SIZES.first(), HAND_SIZES[7], HAND_SIZES.last())) {
            val r = Mittens.result(ok(MittenInput(g, h.palmCm, h.lengthCm, h.thumbCm, 4.0, method = m)))
            val texts = r.steps.map { it.text } + r.tables.flatMap { t -> t.rows.map { it.cells[1.coerceAtMost(it.cells.size - 1)] } }
            for (text in texts) {
                bad.findAll(text).forEach {
                    val n = it.groupValues[1].toInt()
                    assertEquals(plural(n, "петля", "петли", "петель"), it.groupValues[2], "«$text»")
                }
                Regex("""Ряды (\d+)–(\d+)""").findAll(text).forEach { assertTrue(it.groupValues[1] != it.groupValues[2], "«$text»") }
            }
        }
    }

    @Test
    fun `малыш и самый большой размер`() {
        assertConsistent(ok(MittenInput(Gauge(30.0, 40.0), 9.0, 7.0, 2.0, 1.0)))
        assertConsistent(ok(MittenInput(Gauge(22.0, 30.0), 28.0, 26.0, 10.0, 15.0)))
    }

    @Test
    fun `слишком короткая кисть — ошибка у поля длины кисти`() {
        val r = Mittens.plan(womanM.copy(palmCm = 28.0, handCm = 7.0))
        assertTrue(r is Calc.Invalid)
        assertTrue(Mittens.HAND in r.errors, "${r.errors}")
    }

    @Test
    fun `слишком мало петель — ошибка у поля обхвата`() {
        val r = Mittens.plan(MittenInput(Gauge(8.0, 10.0), 9.0, 10.0, 3.0, 2.0))
        assertTrue(r is Calc.Invalid)
        assertTrue(Mittens.PALM in r.errors)
    }

    @Test
    fun `пример считается`() {
        assertTrue(Mittens.calculate(Mittens.example) is Calc.Ok)
    }
}
