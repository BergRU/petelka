// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.CrochetScarf
import io.github.bergru.petelka.engine.crochet.CrochetScarfInput
import io.github.bergru.petelka.engine.crochet.CrochetScarfPlan
import io.github.bergru.petelka.engine.crochet.CrochetStitch
import io.github.bergru.petelka.engine.crochet.ScarfBorder
import io.github.bergru.petelka.engine.crochet.ScarfItem
import io.github.bergru.petelka.engine.crochet.SnoodJoin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class CrochetScarfTest {
    private val g = Gauge(14.0, 11.0)
    private val scarf = CrochetScarfInput(g, ScarfItem.SCARF, CrochetStitch.HDC, 20.0, 150.0, SnoodJoin.SEW, ScarfBorder.ONE)

    private fun ok(i: CrochetScarfInput): CrochetScarfPlan = when (val r = CrochetScarf.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ошибки: ${r.errors}")
    }

    private fun check(p: CrochetScarfPlan) {
        val i = p.input
        val gg = i.gauge
        if (!p.ring) {
            // столбиков в ряду 1 «как на бумаге»: пропущено 1/2/3 в. п.; у пссн и ссн они считаются первым столбиком
            val skipped = when (i.stitch) { CrochetStitch.SC -> 1; CrochetStitch.HDC -> 2; CrochetStitch.DC -> 3 }
            val first = if (i.stitch.liftCounts) 1 else 0
            assertEquals(p.stitchesAcross, p.foundationChain - skipped + first, "столбиков в ряду 1")
        }
        assertEquals(if (p.ring) p.stitchesAcross else p.stitchesAcross + i.stitch.foundationExtra, p.foundationChain)
        assertEquals(p.stitchesAcross / gg.stitchesPerCm, if (p.ring) p.actualLengthCm else if (i.item == ScarfItem.SNOOD) p.actualWidthCm else p.actualWidthCm, 1e-9)
        assertTrue(p.checkpoints.zipWithNext().all { (a, b) -> b.second > a.second })
        assertEquals(p.rows, p.checkpoints.last().second)
        val r = CrochetScarf.result(p)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        assertTrue(r.fabricAreaCm2!! >= p.actualWidthCm * p.actualLengthCm - 1e-6)
    }

    @Test
    fun `шарф пссн как вручную`() {
        val p = ok(scarf)
        // 20 см × 1,4 = 28 пссн; цепочка: 2 пропущенные в. п. = первый пссн, значит 28 + 1 = 29; 150 см × 1,1 = 165 рядов
        assertEquals(28, p.stitchesAcross)
        assertEquals(29, p.foundationChain)
        assertEquals(165, p.rows)
        assertEquals(150.0, p.actualLengthCm, 1e-9)
        // сторона 165 × 1,5 = 247,5 → 248; круг: 2·248 + 2·28 + 8 = 560
        assertEquals(560, p.borderStitches)
        assertEquals(10 to 11, p.checkpoints.first()) // 10 см × 1,1 = ряд 11
        assertEquals(150 to 165, p.checkpoints.last())
        check(p)
    }

    @Test
    fun `подъём по столбикам`() {
        val sc = ok(scarf.copy(stitch = CrochetStitch.SC, border = ScarfBorder.NONE))
        assertEquals(sc.stitchesAcross + 1, sc.foundationChain)
        assertEquals(0, sc.borderStitches)
        val dc = ok(scarf.copy(gauge = Gauge(16.0, 8.0), stitch = CrochetStitch.DC))
        assertEquals(32, dc.stitchesAcross)
        assertEquals(34, dc.foundationChain)
        assertEquals(120, dc.rows)
    }

    @Test
    fun `снуд кольцом и со швом`() {
        val ring = ok(scarf.copy(item = ScarfItem.SNOOD, widthCm = 25.0, lengthCm = 60.0, join = SnoodJoin.RING, border = ScarfBorder.TWO))
        // обхват 60 × 1,4 = 84 петли в круге; высота 25 × 1,1 = 27,5 → 28 кругов
        assertEquals(84, ring.stitchesAcross)
        assertEquals(84, ring.foundationChain)
        assertEquals(28, ring.rows)
        assertEquals(168, ring.borderStitches)
        check(ring)
        val sew = ok(scarf.copy(item = ScarfItem.SNOOD, widthCm = 25.0, lengthCm = 60.0, join = SnoodJoin.SEW))
        assertEquals(35, sew.stitchesAcross)
        assertEquals(66, sew.rows)
        check(sew)
    }

    @Test
    fun `плед и крайние размеры`() {
        check(ok(scarf.copy(item = ScarfItem.BLANKET, widthCm = 180.0, lengthCm = 220.0)))
        check(ok(scarf.copy(gauge = Gauge(45.0, 60.0), item = ScarfItem.BLANKET, widthCm = 250.0, lengthCm = 300.0)))
        check(ok(scarf.copy(gauge = Gauge(3.0, 2.0), widthCm = 12.0, lengthCm = 140.0)))
    }

    @Test
    fun `ошибки сочетаний`() {
        fun onField(i: CrochetScarfInput, field: String) {
            val r = CrochetScarf.plan(i)
            assertTrue(r is Calc.Invalid && field in r.errors && GENERAL_ERROR !in r.errors, "$field: $r")
        }
        onField(scarf.copy(widthCm = 90.0), CrochetScarf.WIDTH)
        onField(scarf.copy(lengthCm = 30.0), CrochetScarf.LENGTH)
        // мягкие границы — не ошибки, а заметки
        for (i in listOf(
            scarf.copy(widthCm = 60.0), scarf.copy(lengthCm = 50.0),
            scarf.copy(item = ScarfItem.SNOOD, lengthCm = 45.0), scarf.copy(item = ScarfItem.SNOOD, widthCm = 70.0, lengthCm = 100.0),
            scarf.copy(item = ScarfItem.BLANKET, widthCm = 30.0, lengthCm = 100.0),
        )) {
            assertTrue(CrochetScarf.result(ok(i)).notes.isNotEmpty())
        }
        val tiny = CrochetScarf.plan(scarf.copy(gauge = Gauge(3.0, 2.0), widthCm = 8.0, lengthCm = 100.0))
        assertTrue(tiny is Calc.Invalid && CrochetScarf.WIDTH in tiny.errors)
        val ringTiny = CrochetScarf.plan(scarf.copy(gauge = Gauge(3.0, 2.0), item = ScarfItem.SNOOD, widthCm = 25.0, lengthCm = 10.0, join = SnoodJoin.RING))
        assertTrue(ringTiny is Calc.Invalid && CrochetScarf.SNOOD_C in ringTiny.errors)
    }

    @Test
    fun `снуд читает свои поля, шарф свои`() {
        val base = CrochetScarf.defaults() + CrochetScarf.example
        val snood = base + mapOf(CrochetScarf.ITEM to "SNOOD", CrochetScarf.SNOOD_H to "25", CrochetScarf.SNOOD_C to "60") -
            CrochetScarf.WIDTH - CrochetScarf.LENGTH
        assertTrue(CrochetScarf.calculate(snood) is Calc.Ok)
        val flat = base - CrochetScarf.SNOOD_H - CrochetScarf.SNOOD_C - CrochetScarf.JOIN
        assertTrue(CrochetScarf.calculate(flat) is Calc.Ok)
        val noHeight = snood - CrochetScarf.SNOOD_H
        val r = CrochetScarf.calculate(noHeight)
        assertTrue(r is Calc.Invalid && CrochetScarf.SNOOD_H in r.errors)
    }

    @Test
    fun `ошибки ввода и пресеты`() {
        val bad = CrochetScarf.calculate(CrochetScarf.example + (CrochetScarf.WIDTH to ""))
        assertTrue(bad is Calc.Invalid && CrochetScarf.WIDTH in bad.errors)
        for (p in CrochetScarf.presets) {
            val r = CrochetScarf.calculate(CrochetScarf.defaults() + CrochetScarf.example + p.values)
            assertTrue(r is Calc.Ok, "${p.title}: $r")
        }
    }
}
