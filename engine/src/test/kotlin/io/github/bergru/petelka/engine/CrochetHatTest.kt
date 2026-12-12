// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.CrochetHat
import io.github.bergru.petelka.engine.crochet.CrochetHatInput
import io.github.bergru.petelka.engine.crochet.CrochetHatPlan
import io.github.bergru.petelka.engine.crochet.CrochetHatEdge
import io.github.bergru.petelka.engine.crochet.CrochetHatFit
import io.github.bergru.petelka.engine.crochet.CrochetHatPart
import io.github.bergru.petelka.engine.crochet.CrochetStitch
import io.github.bergru.petelka.engine.knit.HEAD_SIZES
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class CrochetHatTest {
    private val gSc = Gauge(16.0, 18.0)
    private val adultSc = CrochetHatInput(gSc, 56.0, 21.0, 3.0, CrochetStitch.SC, CrochetHatFit.REGULAR, CrochetHatEdge.SC_ROUNDS)

    private fun ok(i: CrochetHatInput): CrochetHatPlan = when (val r = CrochetHat.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun assertConsistent(p: CrochetHatPlan) {
        val r = p.input.stitch.ringStitches
        assertEquals(p.totalRounds, p.rounds.size)
        assertEquals((1..p.totalRounds).toList(), p.rounds.map { it.round })
        var prev = 0
        for (x in p.rounds) {
            assertEquals(prev + x.increases, x.stitches, "круг ${x.round}: предыдущий + прибавки")
            prev = x.stitches
        }
        assertEquals(r, p.rounds.first().stitches)
        val crown = p.rounds.filter { it.part == CrochetHatPart.CROWN }
        assertEquals(p.finalStitches, crown.last().stitches)
        crown.dropLast(1).forEach { assertEquals(r * it.round, it.stitches, "полный круг ${it.round}") }
        assertTrue(crown.last().increases in 1..r)
        assertTrue(p.rounds.filter { it.part != CrochetHatPart.CROWN }.all { it.stitches == p.finalStitches && it.increases == 0 })
        assertTrue(crown.dropLast(1).all { it.increases == r })
        // полный круг: повтор укладывается в предыдущий круг ровно
        crown.drop(1).filter { it.increases == r && it.stitches == r * it.round }.forEach {
            val m = it.plain
            val o = it.offset
            val used = if (m == 0) r else if (o == 0) r * (m + 1) else o + (r - 1) * (m + 1) + 1 + (m - o)
            assertEquals(r * (it.round - 1), used, "круг ${it.round}: повтор покрывает предыдущий круг")
        }
        assertEquals(p.finalStitches / p.input.gauge.stitchesPerCm, p.circumferenceCm, 1e-9)
        // глубина сходится с заказанной с точностью до одного круга
        assertTrue(abs(p.totalCm - p.input.depthCm) <= p.roundCm, "глубина ${p.totalCm} ~ ${p.input.depthCm}")
        // окружность — с точностью до петли (у резинки чётное число: до двух)
        val want = p.input.headCm * (1 + p.input.fit.ease)
        val tol = (if (p.input.edge == CrochetHatEdge.RELIEF_RIB) 1.0 else 0.5) / p.input.gauge.stitchesPerCm + 1e-6
        assertTrue(abs(p.circumferenceCm - want) <= tol, "окружность ${p.circumferenceCm} ~ $want")
        assertTrue(abs(p.circumferenceCm - want) <= 1.0, "окружность не дальше 1 см от цели")
        val res = CrochetHat.result(p)
        res.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        assertTrue(res.fabricAreaCm2!! > 0)
    }

    @Test
    fun `взрослая шапка из сбн считается как вручную`() {
        val p = ok(adultSc)
        // 56 × 0,96 × 1,6 = 86,0 → 86 петель; 86 / 6 → 15 кругов: 14 полных (до 84) и круг 15 с 2 прибавками
        assertEquals(86, p.finalStitches)
        assertEquals(15, p.crownRounds)
        assertEquals(2, p.rounds[14].increases)
        assertEquals("(приб, 41 сбн) × 2", p.rounds[14].text)
        // Край 3 см: круг сбн = 1/1,8 = 0,556 см, 3 / 0,556 = 5,4, значит 5 кругов (2,78 см)
        assertEquals(5, p.edgeRounds)
        // (21 − 2,78) × 1,8 = 32,8 → 33 ряда, минус 15 на макушку = 18
        assertEquals(18, p.bodyRounds)
        assertEquals(38, p.totalRounds)
        assertEquals("6 сбн в кольцо", p.rounds[0].text)
        assertEquals("(приб) × 6", p.rounds[1].text)
        assertEquals("(приб, 1 сбн) × 6", p.rounds[2].text)
        // круг 5: 4 круга по 6 = 24 петли → 30; m = 3, нечётный круг: сдвиг o = 1
        assertEquals("1 сбн, (приб, 3 сбн) × 5, приб, 2 сбн", p.rounds[4].text)
        assertEquals(30, p.rounds[4].stitches)
        assertEquals("(приб, 12 сбн) × 6", p.rounds[13].text)
        assertConsistent(p)
    }

    @Test
    fun `ссн с рельефной резинкой`() {
        val i = CrochetHatInput(Gauge(14.0, 8.0), 56.0, 21.0, 5.0, CrochetStitch.DC, CrochetHatFit.LOOSE, CrochetHatEdge.RELIEF_RIB)
        val p = ok(i)
        // 56 × 1,4 = 78,4 → чётное 78; 78 / 12 → 7 кругов: 6 полных (до 72) и круг 7 с 6 прибавками
        assertEquals(78, p.finalStitches)
        assertEquals(7, p.crownRounds)
        assertEquals(6, p.rounds[6].increases)
        assertEquals("3 в. п. и 11 ссн в кольцо (всего 12)", p.rounds[0].text)
        assertEquals(4, p.edgeRounds) // 5 см / 1,25 см
        assertEquals("подъём, (вогнутый ссн, выпуклый ссн) × 38, вогнутый ссн", p.rounds.last().text)
        assertEquals(6, p.bodyRounds) // 16 см × 0,8 = 12,8 → 13, минус 7
        assertConsistent(p)
        val hdc = ok(i.copy(stitch = CrochetStitch.HDC, gauge = Gauge(14.0, 10.0)))
        assertEquals("2 в. п. и 7 пссн в кольцо (всего 8)", hdc.rounds[0].text)
    }

    @Test
    fun `прибавки сдвигаются в нечётных кругах`() {
        val p = ok(adultSc)
        val full = p.rounds.filter { it.part == CrochetHatPart.CROWN && it.round in 5..14 }
        assertTrue(full.filter { it.round % 2 == 1 }.all { it.offset > 0 })
        assertTrue(full.filter { it.round % 2 == 0 }.all { it.offset == 0 })
    }

    @Test
    fun `два круга макушки не ссылаются на круги 3 и 4`() {
        val p = ok(CrochetHatInput(Gauge(4.17, 4.0), 30.0, 15.0, 2.0, CrochetStitch.SC, CrochetHatFit.REGULAR, CrochetHatEdge.SC_ROUNDS))
        assertEquals(2, p.crownRounds)
        val text = CrochetHat.result(p).steps.joinToString(" ") { it.text }
        assertTrue("круг 3" !in text && "круг 4" !in text)
    }

    @Test
    fun `высокие ряды дают предупреждение про чашу`() {
        val r = CrochetHat.result(ok(adultSc.copy(gauge = Gauge(16.0, 10.0))))
        assertTrue(r.notes.any { "чашей" in it })
        assertTrue(CrochetHat.result(ok(adultSc)).notes.none { "чашей" in it || "оборкой" in it })
    }

    @Test
    fun `все столбики и посадки сходятся`() {
        for (st in CrochetStitch.entries) for (fit in CrochetHatFit.entries) for (head in listOf(38.0, 47.0, 56.0, 61.0)) {
            val edge = if (st == CrochetStitch.SC) CrochetHatEdge.SC_ROUNDS else CrochetHatEdge.RELIEF_RIB
            val rows = if (st == CrochetStitch.SC) 18.0 else if (st == CrochetStitch.HDC) 13.0 else 9.0
            val i = CrochetHatInput(Gauge(16.0, rows), head, head / 2.7, 3.0, st, fit, edge)
            when (val r = CrochetHat.plan(i)) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> assertTrue(r.errors.isNotEmpty())
            }
        }
    }

    @Test
    fun `рельефная резинка на сбн — ошибка сочетания`() {
        val r = CrochetHat.plan(adultSc.copy(edge = CrochetHatEdge.RELIEF_RIB))
        assertTrue(r is Calc.Invalid && GENERAL_ERROR in r.errors)
    }

    @Test
    fun `слишком мелкий круг и слишком мелкая глубина`() {
        val thick = CrochetHat.plan(adultSc.copy(gauge = Gauge(3.0, 3.0), headCm = 30.0, depthCm = 30.0))
        assertTrue(thick is Calc.Invalid && CrochetHat.HEAD in thick.errors)
        val shallow = CrochetHat.plan(adultSc.copy(depthCm = 9.0))
        assertTrue(shallow is Calc.Invalid && CrochetHat.DEPTH in shallow.errors)
        val edgeTall = CrochetHat.plan(adultSc.copy(depthCm = 9.0, edgeCm = 10.0))
        assertTrue(edgeTall is Calc.Invalid && CrochetHat.EDGE_CM in edgeTall.errors)
    }

    @Test
    fun `тонкая пряжа и все пресеты`() {
        assertConsistent(ok(adultSc.copy(gauge = Gauge(45.0, 60.0), depthCm = 35.0)))
        for (h in HEAD_SIZES) {
            val vals = CrochetHat.defaults() + CrochetHat.example +
                CrochetHat.presets.first { it.title.startsWith(h.title) }.values
            assertTrue(CrochetHat.calculate(vals) is Calc.Ok, h.title)
        }
    }

    @Test
    fun `ошибки ввода по полям`() {
        val bad = CrochetHat.calculate(CrochetHat.example + (CrochetHat.HEAD to "10"))
        assertTrue(bad is Calc.Invalid && CrochetHat.HEAD in bad.errors)
        val empty = CrochetHat.calculate(CrochetHat.example - CrochetHat.DEPTH)
        assertTrue(empty is Calc.Invalid && CrochetHat.DEPTH in empty.errors)
    }
}
