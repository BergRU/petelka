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
        assertEquals(p.castOn, 2 * p.front + 2 * p.sleeveTop + 4, "набор = перед + спинка + рукава + линии")
        assertEquals(0, p.castOn % 2, "набор чётный (резинка 1×1)")
        assertEquals(p.castOn + 8 * p.fullRounds + 4 * p.bodyOnlyRounds, p.totalAtEnd, "прибавки реглана: 8 за полный круг, 4 за круг для корпуса")
        assertEquals(p.totalAtEnd, 2 * p.frontEnd + 2 * p.sleeveEnd + 4, "части на глубине проймы сходятся с общим числом")
        assertEquals(p.frontEnd, p.front + 2 * p.k)
        assertEquals(p.sleeveEnd, p.sleeveTop + 2 * p.fullRounds)
        assertEquals(p.bodyStitches, 2 * p.frontEnd + 2 * p.underarm, "корпус = перед + спинка + подрезы")
        assertEquals(p.sleeveStart, p.sleeveEnd + 2 + p.underarm, "рукав = рукавные + линии + подрез")
        assertEquals(p.bicepsStitches, p.sleeveStart, "ширина рукава после разделения = мерке")
        assertTrue(Math.abs(p.bodyStitches - 2 * p.halfChest) <= 2, "корпус даёт обхват груди")
        assertTrue(p.sleeveTop >= 6 && p.front >= 4 && p.fullRounds >= 1)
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
        // горловина 51 × 2,2 = 112,2 → 112 (чётное). S0 = ((74-2-116) + 54)/2 = 5 < 6 → берём S = 6, F = 54-6 = 48
        // u0 = 5 % от 232 = 12; полных кругов ks = round((74-6-2-12)/2) = 27; u = 74-6-2-54 = 12 (рукав ровно 74)
        // кругов только для корпуса kb = round((116-48-54-12)/2) = 1; всего K = 28
        assertEquals(112, p.castOn)
        assertEquals(48, p.front)
        assertEquals(6, p.sleeveTop)
        assertEquals(27, p.fullRounds)
        assertEquals(1, p.bodyOnlyRounds)
        assertEquals(28, p.k)
        assertEquals(12, p.underarm)
        // глубина 21 см × 3 = 63 ряда; резинка 6 рядов, ряд разметки 7, прибавки с 8-го через ряд: 8…62
        assertEquals(63, p.lastRaglanRow)
        assertEquals(8, p.incRows.first())
        assertEquals(62, p.incRows.last())
        assertEquals(332, p.totalAtEnd) // 112 + 8×27 + 4×1
        assertEquals(104, p.frontEnd)
        assertEquals(60, p.sleeveEnd)
        assertEquals(232, p.bodyStitches)
        assertEquals(74, p.sleeveStart)
        assertEquals(16, p.sleeveDecRows.size) // (74 − 42) / 2, запястье 16 × 1,2 × 2,2 = 42
        assertEquals(42, p.sleeveEnd2)
        assertEquals(3, p.shortPairs)
        assertConsistent(p)
        // укороченные ряды: точное место в описании
        val step = RaglanSweater.result(p).steps.first { it.title == "Приподнятая спинка" }
        assertTrue("после ряда 7 и до ряда 8" in step.text && "обмотку вместе с её петлёй" in step.text)
    }

    @Test
    fun `узкий рукав в наборе не уже 6 петель, а ширина рукава сохраняется`() {
        // оверсайз и маленькая горловина: расчётный рукав в наборе вышел бы 2 петли
        val p = ok(womanM.copy(ease = Ease.OVERSIZE, neckCm = 49.0))
        assertTrue(p.sleeveWidened && p.bodyOnlyRounds > 0)
        assertConsistent(p)
        assertTrue(RaglanSweater.result(p).notes.any { "только на переде и спинке" in it })
    }

    @Test
    fun `все размеры таблицы считаются на обычной плотности`() {
        for (s in BODY_SIZES) {
            val i = RaglanInput(g, s.chestCm, Ease.STRAIGHT, s.lengthCm, s.armholeCm, s.neckCm, s.sleeveCm, s.bicepsCm, s.wristCm)
            assertConsistent(ok(i))
        }
    }

    @Test
    fun `полный перебор размеров, фасонов и плотностей без мусора`() {
        val gauges = listOf(Gauge(22.0, 30.0), Gauge(14.0, 20.0), Gauge(30.0, 42.0), Gauge(10.0, 14.0), Gauge(40.0, 56.0))
        var okCount = 0
        for (s in BODY_SIZES) for (e in Ease.entries) for (gauge in gauges) for (raised in listOf(true, false)) {
            val i = RaglanInput(gauge, s.chestCm, e, s.lengthCm, s.armholeCm, s.neckCm, s.sleeveCm, s.bicepsCm, s.wristCm, raised)
            when (val r = RaglanSweater.plan(i)) {
                is Calc.Ok -> {
                    okCount++
                    assertConsistent(r.value, gauge)
                    assertCleanResult("${s.title}/$e/$gauge", RaglanSweater.result(r.value))
                }
                is Calc.Invalid -> assertTrue(r.errors.isNotEmpty() && r.errors.values.all { it.isNotBlank() })
            }
        }
        assertTrue(okCount > 200, "расчётов слишком мало: $okCount")
    }

    @Test
    fun `слишком узкая горловина`() {
        assertTrue(SweaterFields.NECK in errors(womanM.copy(neckCm = 40.0)))
        // ребёнок: по обхвату головы горловина 30 см не пройдёт
        val kid = womanM.copy(chestCm = 50.0, lengthCm = 32.0, armholeCm = 13.0, neckCm = 30.0, sleeveCm = 20.0, bicepsCm = 16.0, wristCm = 11.0)
        assertTrue(SweaterFields.NECK in errors(kid))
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

    private fun assertCleanResult(name: String, r: PatternResult) {
        val texts = r.steps.map { it.text } + r.notes + r.tables.flatMap { t -> t.rows.flatMap { it.cells } }
        texts.forEach {
            assertTrue("NaN" !in it && "Infinity" !in it && "null" !in it, "$name: мусор в «$it»")
            assertTrue(!Regex("(^|[ (])-\\d").containsMatchIn(it), "$name: отрицательное число в «$it»")
        }
        r.tables.forEach { t ->
            t.rows.forEach { row ->
                row.cells.drop(1).filter { c -> c.all { ch -> ch.isDigit() } }.forEach { c -> assertTrue(c.toInt() > 0, "$name: нулевая ячейка") }
            }
        }
        assertTrue(r.fabricAreaCm2!! > 0)
    }
}
