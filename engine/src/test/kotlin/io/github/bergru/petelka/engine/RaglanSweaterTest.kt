// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.BODY_SIZES
import io.github.bergru.petelka.engine.knit.Ease
import io.github.bergru.petelka.engine.knit.RaglanInput
import io.github.bergru.petelka.engine.knit.RaglanPlan
import io.github.bergru.petelka.engine.knit.RaglanSweater
import io.github.bergru.petelka.engine.knit.SweaterFields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class RaglanSweaterTest {
    private val g = Gauge(22.0, 30.0)
    private val womanM = RaglanInput(g, 96.0, Ease.STRAIGHT, 61.0, 21.0, 51.0, 44.0, 29.0, 16.0, raisedBack = true)

    private fun ok(i: RaglanInput): RaglanPlan = when (val r = RaglanSweater.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun errors(i: RaglanInput): Map<String, String> = when (val r = RaglanSweater.plan(i)) {
        is Calc.Ok -> fail("ожидалась ошибка")
        is Calc.Invalid -> r.errors
    }

    private fun assertConsistent(p: RaglanPlan, gauge: Gauge = g) {
        val k = p.k
        assertEquals(p.castOn, 2 * p.front + 2 * p.sleeveTop + 4, "набор = перед + спинка + рукава + линии")
        assertEquals(0, p.castOn % 2, "набор чётный (резинка 1×1)")
        assertEquals(p.castOn + 8 * k, p.totalAtEnd, "прибавки реглана: по 8 за круг")
        assertEquals(p.totalAtEnd, 2 * p.frontEnd + 2 * p.sleeveEnd + 4, "части на глубине проймы сходятся с общим числом")
        assertEquals(p.frontEnd, p.front + 2 * k)
        assertEquals(p.sleeveEnd, p.sleeveTop + 2 * k)
        assertEquals(p.bodyStitches, 2 * p.frontEnd + 2 * p.underarm, "корпус = перед + спинка + подрезы")
        assertEquals(p.sleeveStart, p.sleeveEnd + 2 + p.underarm, "рукав = рукавные + линии + подрез")
        assertEquals(p.bodyStitches, 2 * p.halfChest, "корпус даёт обхват груди")
        assertTrue(p.underarm >= 2)
        assertTrue(p.incRows.zipWithNext().all { (a, b) -> b > a }, "ряды прибавок растут")
        assertTrue(p.incRows.first() > p.setupRow && p.incRows.last() <= p.lastRaglanRow, "прибавки внутри реглана")
        assertEquals(p.sleeveStart - 2 * p.sleeveDecRows.size, p.sleeveEnd2, "убавки рукава сходятся")
        assertTrue(p.sleeveCuffStitches % 2 == 0 && p.sleeveCuffStitches in p.sleeveEnd2 - 1..p.sleeveEnd2)
        assertTrue(p.sleeveDecRows.zipWithNext().all { (a, b) -> b > a } && p.sleeveDecRows.all { it in 1..p.sleeveMainRows })
        val r = RaglanSweater.result(p)
        assertEquals(p.totalAtEnd.toString(), r.tables.first().rows.last().cells[2])
        val bodyRows = p.lastRaglanRow + p.bodyStraightRows + p.hemRows
        assertTrue(Math.abs(gauge.cmOfRows(bodyRows) - p.input.lengthCm) < 1.2, "длина по рядам ${gauge.cmOfRows(bodyRows)}")
        assertTrue(r.fabricAreaCm2!! > 0)
    }

    @Test
    fun `женский 48 прямой считается как вручную`() {
        val p = ok(womanM)
        // грудь 96 × 1,10 = 105,6 см × 2,2 = 232,3 п. → половина 116; плечо 29 × 1,16 = 33,6 × 2,2 = 74 п.
        // горловина 51 × 2,2 = 112,2 → 112 (чётное). S = ((74-2-116) + 54)/2 = 5, F = 54-5 = 49
        // u0 = 5 % от 232 = 12; k = round((116-49-12)/2) = 28; u = 116-49-56 = 11
        assertEquals(112, p.castOn)
        assertEquals(49, p.front)
        assertEquals(5, p.sleeveTop)
        assertEquals(28, p.k)
        assertEquals(11, p.underarm)
        // глубина 21 см × 3 = 63 ряда; резинка 6 рядов, ряд разметки 7, прибавки с 8-го через ряд: 8…62
        assertEquals(63, p.lastRaglanRow)
        assertEquals(8, p.incRows.first())
        assertEquals(62, p.incRows.last())
        assertEquals(336, p.totalAtEnd) // 112 + 8×28
        assertEquals(105, p.frontEnd)
        assertEquals(61, p.sleeveEnd)
        assertEquals(232, p.bodyStitches)
        assertEquals(74, p.sleeveStart)
        assertEquals(16, p.sleeveDecRows.size) // (74 − 42) / 2, запястье 16 × 1,2 × 2,2 = 42
        assertEquals(42, p.sleeveEnd2)
        assertEquals(3, p.shortPairs)
        assertConsistent(p)
    }

    @Test
    fun `все размеры таблицы считаются на обычной плотности`() {
        for (s in BODY_SIZES) {
            val i = RaglanInput(g, s.chestCm, Ease.STRAIGHT, s.lengthCm, s.armholeCm, s.neckCm, s.sleeveCm, s.bicepsCm, s.wristCm)
            assertConsistent(ok(i))
        }
    }

    @Test
    fun `все фасоны и разная плотность дают расчёт или понятную ошибку`() {
        for (s in BODY_SIZES) for (e in Ease.entries) for (gauge in listOf(Gauge(22.0, 30.0), Gauge(14.0, 20.0), Gauge(30.0, 40.0))) {
            val i = RaglanInput(gauge, s.chestCm, e, s.lengthCm, s.armholeCm, s.neckCm, s.sleeveCm, s.bicepsCm, s.wristCm)
            when (val r = RaglanSweater.plan(i)) {
                is Calc.Ok -> assertConsistent(r.value, gauge)
                is Calc.Invalid -> assertTrue(r.errors.isNotEmpty() && r.errors.values.all { it.isNotBlank() })
            }
        }
    }

    @Test
    fun `толстая и тонкая пряжа`() {
        val thickG = Gauge(14.0, 20.0)
        val thick = ok(womanM.copy(gauge = thickG))
        assertConsistent(thick, thickG)
        val thinG = Gauge(30.0, 42.0)
        val thin = ok(womanM.copy(gauge = thinG))
        assertConsistent(thin, thinG)
        assertTrue(thin.castOn > thick.castOn)
    }

    @Test
    fun `если рядов не хватает, прибавки идут подряд`() {
        val p = ok(womanM.copy(armholeCm = 17.0))
        assertConsistent(p)
        val gaps = p.incRows.zipWithNext().map { (a, b) -> b - a }
        assertTrue(gaps.any { it == 1 }, "часть кругов подряд: $gaps")
    }

    @Test
    fun `без приподнятой спинки`() {
        assertEquals(0, ok(womanM.copy(raisedBack = false)).shortPairs)
    }

    @Test
    fun `ошибки ввода`() {
        assertTrue(SweaterFields.NECK in errors(womanM.copy(neckCm = 100.0)))
        assertTrue(SweaterFields.WRIST in errors(womanM.copy(wristCm = 40.0)))
        assertTrue(SweaterFields.SLEEVE in errors(womanM.copy(sleeveCm = 90.0)))
        assertTrue(SweaterFields.ARMHOLE in errors(womanM.copy(armholeCm = 70.0)))
        assertTrue(SweaterFields.LENGTH in errors(womanM.copy(lengthCm = 25.0, armholeCm = 24.0)))
        assertTrue(SweaterFields.ARMHOLE in errors(womanM.copy(armholeCm = 8.0)))
    }

    @Test
    fun `форма считает пример и пустые поля`() {
        assertTrue(RaglanSweater.calculate(RaglanSweater.example) is Calc.Ok)
        val e = RaglanSweater.calculate(mapOf(Inputs.STITCHES to "22", Inputs.ROWS to "30"))
        assertTrue(e is Calc.Invalid && SweaterFields.CHEST in e.errors)
    }
}
