// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.Beanie
import io.github.bergru.petelka.engine.knit.BeanieInput
import io.github.bergru.petelka.engine.knit.BeaniePlan
import io.github.bergru.petelka.engine.knit.Crown
import io.github.bergru.petelka.engine.knit.Fit
import io.github.bergru.petelka.engine.knit.HEAD_SIZES
import io.github.bergru.petelka.engine.knit.Rib
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class BeanieTest {
    private val g = Gauge(22.0, 30.0)
    private val adultM = BeanieInput(
        g, 56.0, 21.0, 4.0, Fit.REGULAR, Rib.RIB_2X2, Beanie.Style.PLAIN, Beanie.Top.WEDGES, 8,
    )

    private fun ok(i: BeanieInput): BeaniePlan = when (val r = Beanie.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun assertConsistent(p: BeaniePlan) {
        val i = p.input
        assertEquals(0, p.castOn % i.rib.multiple, "кратно резинке")
        val groups = when (i.top) { Beanie.Top.WEDGES -> i.wedges; Beanie.Top.STAR -> 6; Beanie.Top.CINCH -> 8 }
        assertEquals(0, p.castOn % groups, "кратно числу клиньев")
        assertEquals(p.depthRows, p.bandRows + p.bodyRows + p.crownRows, "ряды наружного слоя сходятся")
        assertEquals(p.crownRows, p.crown.size)
        assertEquals(p.firstCrownRow, p.crown.first().row)
        assertEquals(p.totalRows, p.crown.last().row, "последний ряд таблицы — последний ряд шапки")
        assertTrue(p.crown.zipWithNext().all { (a, b) -> b.row == a.row + 1 }, "ряды подряд")
        assertEquals(p.castOn - p.finalStitches, p.crown.sumOf { it.decreases }, "убавки сходятся")
        var left = p.castOn
        for (c in p.crown) {
            left -= c.decreases
            assertEquals(left, c.left, "петли после ряда ${c.row}")
        }
        assertEquals(if (i.top == Beanie.Top.CINCH) p.castOn / 8 else groups, p.finalStitches)
        assertEquals(p.depthRows + 1, p.outerProfile().size)
        if (i.style == Beanie.Style.DOUBLE) {
            assertEquals(p.innerRows + 1, p.foldRow)
            assertEquals(p.foldRow + 1, p.firstBandRow)
            assertEquals(p.innerRows + 1 + p.depthRows, p.totalRows)
        } else {
            assertEquals(0, p.foldRow)
            assertEquals(1, p.firstBandRow)
            assertEquals(p.depthRows, p.totalRows)
        }
        val r = Beanie.result(p)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it есть в словаре") }
        assertTrue(r.fabricAreaCm2!! > 0)
    }

    @Test
    fun `бини с клиньями считается как вручную`() {
        val p = ok(adultM)
        // 56 × 0,95 × 2,2 = 117 → кратно lcm(4, 8) = 8 → 120; клин 15 петель
        assertEquals(120, p.castOn)
        assertEquals(15, p.groupStitches)
        assertEquals(63, p.depthRows)      // 21 см × 3 р/см
        assertEquals(12, p.bandRows)       // 4 см × 3
        assertEquals(27, p.crownRows)      // 14 убавок через ряд: 14 + 13
        assertEquals(24, p.bodyRows)       // 63 − 12 − 27
        assertEquals(37, p.firstCrownRow)
        assertEquals(8, p.finalStitches)
        assertConsistent(p)
    }

    @Test
    fun `двойная шапка - слои, сгиб и номера рядов`() {
        val p = ok(adultM.copy(style = Beanie.Style.DOUBLE))
        assertEquals(60, p.innerRows)      // 63 − 3 ряда (1 см)
        assertEquals(61, p.foldRow)
        assertEquals(62, p.firstBandRow)
        assertEquals(98, p.firstCrownRow)  // 61 + 12 + 24 + 1
        assertEquals(124, p.totalRows)     // 61 + 63
        assertConsistent(p)
        val single = Beanie.result(ok(adultM))
        assertTrue(Beanie.result(p).fabricAreaCm2!! > single.fabricAreaCm2!! * 1.8, "пряжи почти вдвое больше")
        assertEquals(2, Beanie.result(p).schematics.size)
    }

    @Test
    fun `звёздочка и стянутая макушка`() {
        val star = ok(adultM.copy(top = Beanie.Top.STAR))
        assertEquals(120, star.castOn)     // кратно lcm(4, 6) = 12
        assertEquals(20, star.groupStitches)
        assertEquals(19, star.crownRows)
        assertEquals(6, star.finalStitches)
        assertEquals(32, star.bodyRows)
        assertConsistent(star)

        val cinch = ok(adultM.copy(top = Beanie.Top.CINCH))
        assertEquals(listOf(60, 60, 30, 15), cinch.crown.map { it.left })
        assertEquals(listOf(60, 0, 30, 15), cinch.crown.map { it.decreases })
        assertEquals(47, cinch.bodyRows)
        assertEquals(15, cinch.finalStitches)
        assertConsistent(cinch)
    }

    @Test
    fun `общий помощник макушки даёт те же числа, что шапка с отворотом`() {
        // как в CuffHatTest: клин 15 петель, 13 убавок через ряд, 27 рядов
        assertEquals(13, Crown.wedgeSpaced(15, 81))
        val rows = Crown.wedges(55, 120, 8, 13)
        assertEquals(27, rows.size)
        assertEquals(8, rows.last().left)
    }

    @Test
    fun `все размеры, виды и макушки сходятся`() {
        var count = 0
        for (size in HEAD_SIZES) for (gauge in listOf(Gauge(14.0, 20.0), Gauge(22.0, 30.0), Gauge(30.0, 40.0)))
            for (style in Beanie.Style.entries) for (top in Beanie.Top.entries) for (rib in Rib.entries)
                for (wedges in Beanie.WEDGE_CHOICES) {
                    if (top != Beanie.Top.WEDGES && wedges != 8) continue
                    val i = BeanieInput(gauge, size.headCm, size.depthCm, size.cuffCm, Fit.REGULAR, rib, style, top, wedges)
                    when (val r = Beanie.plan(i)) {
                        is Calc.Ok -> { assertConsistent(r.value); count++ }
                        is Calc.Invalid -> assertTrue(r.errors.keys.all { it == Beanie.HEAD || it == Beanie.DEPTH })
                    }
                }
        assertTrue(count > 200, "большинство сочетаний считается: $count")
    }

    @Test
    fun `крайние размеры - младенец на толстой пряже и взрослый XL на тонкой`() {
        val baby = ok(BeanieInput(Gauge(12.0, 16.0), 38.0, 12.0, 3.0, Fit.REGULAR, Rib.RIB_1X1, Beanie.Style.PLAIN, Beanie.Top.WEDGES, 4))
        assertEquals(44, baby.castOn)
        assertEquals(11, baby.groupStitches)
        assertConsistent(baby)
        val xl = ok(BeanieInput(Gauge(30.0, 40.0), 61.0, 23.0, 6.0, Fit.LOOSE, Rib.RIB_2X2, Beanie.Style.DOUBLE, Beanie.Top.STAR, 8))
        assertConsistent(xl)
    }

    @Test
    fun `ошибки ввода привязаны к полям`() {
        val shallow = Beanie.calculate(Beanie.example + (Beanie.DEPTH to "8") + (Beanie.BAND to "7"))
        assertTrue(shallow is Calc.Invalid && Beanie.DEPTH in shallow.errors)
        val tiny = Beanie.calculate(
            Beanie.example + (Beanie.HEAD to "30") + (Inputs.STITCHES to "5") + (Beanie.TOP to "CINCH")
        )
        assertTrue(tiny is Calc.Invalid && Beanie.HEAD in tiny.errors)
        val empty = Beanie.calculate(Beanie.example - Beanie.HEAD)
        assertTrue(empty is Calc.Invalid && Beanie.HEAD in empty.errors)
        val bad = Beanie.calculate(Beanie.example + (Beanie.BAND to "50"))
        assertTrue(bad is Calc.Invalid && Beanie.BAND in bad.errors)
    }

    @Test
    fun `высота резинки в пресетах своя, а не высота отворота`() {
        val bands = Beanie.presets.map { it.values.getValue(Beanie.BAND).replace(',', '.').toDouble() }
        assertEquals(2.0, bands.first())
        assertEquals(5.0, bands.last())
        assertTrue(bands.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(bands.all { it in 2.0..5.0 })
    }

    @Test
    fun `ошибка глубины у звёздочки не советует клинья, клинья скрыты`() {
        val star = Beanie.calculate(Beanie.example + (Beanie.TOP to "STAR") + (Beanie.DEPTH to "8") + (Beanie.BAND to "7"))
        val msg = (star as Calc.Invalid).errors.getValue(Beanie.DEPTH)
        assertTrue("клин" !in msg, msg)
        val wedgeMsg = (Beanie.calculate(Beanie.example + (Beanie.DEPTH to "8") + (Beanie.BAND to "7")) as Calc.Invalid).errors.getValue(Beanie.DEPTH)
        assertTrue("клин" in wedgeMsg)
        val w = Beanie.inputs.first { it.id == Beanie.WEDGES }
        assertTrue(!w.isVisible(Beanie.example + (Beanie.TOP to "STAR"), Beanie.inputs))
        assertTrue(w.isVisible(Beanie.example, Beanie.inputs))
    }

    @Test
    fun `двойная шапка - совет по временному набору и пошаговое закрытие`() {
        val r = (Beanie.calculate(Beanie.example + (Beanie.STYLE to "DOUBLE")) as Calc.Ok).value
        assertTrue(r.steps.first { it.title == "Набор петель" }.text.contains("временным способом"))
        val close = r.steps.first { it.title == "Закрыть подкладку" }.text
        assertTrue("1." in close && "4." in close)
    }
}
