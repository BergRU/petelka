// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.hat.CuffHat
import io.github.bergru.petelka.engine.hat.CuffHatInput
import io.github.bergru.petelka.engine.hat.CuffHatPlan
import io.github.bergru.petelka.engine.hat.Fit
import io.github.bergru.petelka.engine.hat.HEAD_SIZES
import io.github.bergru.petelka.engine.hat.Rib
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

class CuffHatTest {
    private val adultM = CuffHatInput(
        stitchesPer10cm = 22.0, rowsPer10cm = 30.0,
        headCm = 56.0, depthCm = 21.0, cuffCm = 6.0,
        fit = Fit.REGULAR, rib = Rib.RIB_2X2, wedges = 8,
    )

    private fun ok(input: CuffHatInput): CuffHatPlan = when (val r = CuffHat.calculate(input)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    /** Общие свойства, которые обязаны выполняться для любой посчитанной шапки. */
    private fun assertConsistent(p: CuffHatPlan) {
        val i = p.input
        assertEquals(0, p.castOn % i.rib.multiple, "набор кратен резинке")
        assertEquals(0, p.castOn % i.wedges, "набор кратен числу клиньев")
        assertEquals(p.totalRows, p.cuffRows + p.bodyRows + p.crownRows, "ряды сходятся")
        assertEquals(p.crownRows, p.crown.size, "в таблице макушки каждый ряд")
        assertEquals(p.firstCrownRow, p.crown.first().row)
        assertEquals(p.totalRows, p.crown.last().row, "последний ряд таблицы — последний ряд шапки")
        assertEquals(p.castOn - p.finalStitches, p.crown.sumOf { it.decreases }, "убавки сходятся")
        assertEquals(i.wedges, p.finalStitches, "в конце по петле на клин")
        assertEquals(p.finalStitches, p.crown.last().stitchesLeft)
        p.crown.forEach { assertEquals(it.stitchesLeft, it.perNeedle.sum(), "раскладка по спицам, ряд ${it.row}") }
        assertEquals(p.totalRows + 1, p.widthProfile().size, "профиль: ряд 0 и все ряды")
        assertTrue(p.crown.zipWithNext().all { (a, b) -> b.row == a.row + 1 }, "ряды идут подряд")
        assertTrue(p.steps.isNotEmpty())
        p.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it есть в словаре") }
    }

    @Test
    fun `взрослая шапка M считается как вручную`() {
        val p = ok(adultM)
        // 56 см × 0,95 × 2,2 п/см = 117 → ближайшее кратное 8 = 120
        assertEquals(120, p.castOn)
        assertEquals(15, p.wedgeStitches)
        assertEquals(18, p.cuffRows)          // 6 см × 3 р/см
        assertEquals(81, p.totalRows)         // (21 + 6) × 3
        assertEquals(27, p.crownRows)         // 14 убавок через ряд: 14 + 13
        assertEquals(36, p.bodyRows)
        assertEquals(55, p.firstCrownRow)
        assertEquals(13, p.spacedDecreases)
        assertEquals(8, p.finalStitches)
        assertConsistent(p)
    }

    @Test
    fun `высокая макушка ужимается до половины глубины`() {
        val p = ok(adultM.copy(wedges = 4))
        assertEquals(116, p.castOn)           // 117 → ближайшее кратное 4
        assertEquals(28, p.wedgeStitches - 1) // 28 рядов с убавками; через ряд вышло бы 55 рядов
        assertEquals(31, p.crownRows)         // а можно не больше половины от 63 рядов глубины
        assertEquals(3, p.spacedDecreases)
        assertConsistent(p)
    }

    @Test
    fun `все размеры из таблицы считаются при обычной плотности`() {
        for (size in HEAD_SIZES) for (w in CuffHat.WEDGE_CHOICES) for (rib in Rib.entries) for (fit in Fit.entries) {
            val p = ok(
                CuffHatInput(22.0, 30.0, size.headCm, size.depthCm, size.cuffCm, fit, rib, w)
            )
            assertConsistent(p)
            assertTrue(p.crownRows <= maxOf(p.wedgeStitches - 1, (p.gauge.rowsFor(size.depthCm) * 0.5).toInt()))
        }
    }

    @Test
    fun `толстая и тонкая пряжа`() {
        assertConsistent(ok(adultM.copy(stitchesPer10cm = 12.0, rowsPer10cm = 16.0)))
        assertConsistent(ok(adultM.copy(stitchesPer10cm = 32.0, rowsPer10cm = 44.0)))
    }

    @Test
    fun `пустые поля дают понятные ошибки по каждому полю`() {
        val r = CuffHat.calculate(CuffHatInput(null, null, null, null, null))
        assertIs<Calc.Invalid>(r)
        assertEquals(Field.entries.toSet(), r.errors.keys)
    }

    @Test
    fun `нереальные числа отклоняются`() {
        val r = CuffHat.calculate(adultM.copy(stitchesPer10cm = 200.0, headCm = 5.0))
        assertIs<Calc.Invalid>(r)
        assertEquals(setOf(Field.GAUGE_STITCHES, Field.HEAD), r.errors.keys)
    }

    @Test
    fun `мелкая глубина при редких рядах — ошибка на глубине`() {
        val r = CuffHat.calculate(adultM.copy(rowsPer10cm = 10.0, depthCm = 8.0, cuffCm = 2.0))
        assertIs<Calc.Invalid>(r)
        assertEquals(setOf(Field.DEPTH), r.errors.keys)
    }

    @Test
    fun `маленькая шапка на чулочных спицах`() {
        val p = ok(adultM.copy(headCm = 38.0, depthCm = 12.0, cuffCm = 3.0))
        assertTrue(p.circumferenceCm < 46)
        assertTrue(p.steps.any { "чулочные" in it.text && it.title == "Набор петель" })
        assertConsistent(p)
    }
}
