// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.BODY_SIZES
import io.github.bergru.petelka.engine.knit.CapKind
import io.github.bergru.petelka.engine.knit.Ease
import io.github.bergru.petelka.engine.knit.SetInInput
import io.github.bergru.petelka.engine.knit.SetInPlan
import io.github.bergru.petelka.engine.knit.SetInSweater
import io.github.bergru.petelka.engine.knit.ShoulderShape
import io.github.bergru.petelka.engine.knit.SweaterFields
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class SetInSweaterTest {
    private val g = Gauge(20.0, 28.0)

    /** Пример: грудь 96 прямой, плечи 38, пройма 21, горловина 17 × 7, длина 61, рукав 44, плечо 29, запястье 16, резинка 6. */
    private val example = SetInInput(
        g, 96.0, Ease.STRAIGHT, 61.0, 21.0, 38.0, 17.0, 7.0, 44.0, 29.0, 16.0, 6.0, ShoulderShape.SLOPE,
    )

    private fun ok(i: SetInInput): SetInPlan = when (val r = SetInSweater.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun errors(i: SetInInput): Map<String, String> = when (val r = SetInSweater.plan(i)) {
        is Calc.Ok -> fail("ожидались ошибки")
        is Calc.Invalid -> r.errors
    }

    private fun assertConsistent(p: SetInPlan) {
        val b = p.body
        val s = p.sleeve
        // Тело: ширина - пройма = плечи = два плеча + горловина.
        assertEquals(b.castOn - 2 * b.shelf - 2 * b.armDecreases, b.topStitches, "пройма сходится")
        assertEquals(b.topStitches, 2 * b.shoulderStitches + b.neckStitches, "плечи + горловина")
        assertEquals(b.neckStitches, b.front.centerBindOff + 2 * b.front.decreases, "горловина переда")
        assertEquals(b.neckStitches, b.back.centerBindOff + 2 * b.back.decreases, "горловина спинки")
        assertEquals(b.shoulderStitches, b.slopeSteps.sum(), "скос плеча")
        assertEquals(1, b.castOn % 2)
        assertEquals(1, s.castOn % 2)
        assertEquals(1, b.topStitches % 2)
        // Ряды = высоты.
        assertEquals(0, b.totalRows % 2)
        assertEquals(1, b.armStart % 2)
        assertEquals(b.totalRows, b.armStart - 1 + b.armRows, "ряды проймы")
        val limit = b.slopeRows.firstOrNull() ?: Int.MAX_VALUE
        assertTrue(b.armDecRows.all { it % 2 == 1 && it > b.armStart + 1 && it < limit })
        assertTrue(b.armDecRows.zipWithNext().all { (x, y) -> y - x == 2 })
        assertTrue(b.front.decRows.last() < b.totalRows && b.back.decRows.last() < b.totalRows)
        // Рукав: прибавки от запястья до бицепса.
        assertEquals(s.bicepsStitches, s.castOn + 2 * s.increases, "прибавки рукава")
        assertEquals(s.increases, s.incRows.size)
        assertTrue(s.incRows.all { it % 2 == 1 && it > s.ribRows && it < s.capStart })
        assertTrue(s.incRows.zipWithNext().all { (x, y) -> y > x })
        // Окат: убавки сходятся, ряды = высоте.
        val dec = s.capSteps.sumOf { it.kind.stitches }
        assertEquals(s.bicepsStitches - 2 * s.shelf - 2 * dec, s.topStitches, "окат сходится")
        assertEquals(s.totalRows, s.capStart + s.capRows - 1, "ряды оката")
        assertEquals(1, s.capStart % 2)
        assertTrue(s.capSteps.zipWithNext().all { (x, y) -> y.row - x.row == x.kind.gap })
        assertEquals(b.shelf, s.shelf)
        // Шов рукава от манжеты до подмышки равен заданной длине (с точностью до округления до чётного числа рядов).
        val rc = p.input.gauge.rowsPerCm
        assertTrue(abs((s.capStart - 1) / rc - p.input.sleeveCm) <= 1.0 / rc + 1e-9, "длина рукава ${(s.capStart - 1) / rc}")
        // Длина оката ~ длина проймы + запас.
        val tol = maxOf(3.0, 0.07 * s.capTargetCm)
        assertTrue(
            abs(s.capLineCm - (p.armholeLoopCm + SetInSweater.CAP_EASE_CM)) <= tol,
            "окат ${s.capLineCm} против проймы ${p.armholeLoopCm}",
        )
        val r = SetInSweater.result(p)
        assertEquals(3, r.schematics.size)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it есть в словаре") }
        r.tables.forEach { t -> assertTrue(t.rows.all { it.cells.size == t.columns.size }) }
        assertEquals("0", r.tables[0].rows.last().cells.last())
        assertEquals("0", r.tables[2].rows.last().cells.last())
        assertTrue(r.fabricAreaCm2!! > 0)
    }

    @Test
    fun `пример считается как вручную`() {
        // Ширина: 96 + 10 % = 105,6 см, пополам 52,8 см × 2 п/см = 105,6 → ближайшее нечётное 105.
        // Плечи 38 см × 2 = 76 → 77 п. Горловина 17 см × 2 = 34 → 35 п. На плечо (77-35)/2 = 21.
        // С каждого края проймы уходит (105-77)/2 = 14: закрытие 6 и 8 убавок (60 %).
        // Ряды: 61 см × 2,8 = 170,8 → 170; резинка 6 × 2,8 = 16,8 → 16; пройма 21 × 2,8 = 58,8 → 58;
        // начало проймы — ряд 170-58+1 = 113.
        val p = ok(example)
        val b = p.body
        assertEquals(105, b.castOn)
        assertEquals(77, b.topStitches)
        assertEquals(35, b.neckStitches)
        assertEquals(21, b.shoulderStitches)
        assertEquals(14, b.armholeTotal)
        assertEquals(6, b.shelf)
        assertEquals(8, b.armDecreases)
        assertEquals(170, b.totalRows)
        assertEquals(16, b.ribRows)
        assertEquals(58, b.armRows)
        assertEquals(113, b.armStart)
        assertEquals((0 until 8).map { 115 + 2 * it }, b.armDecRows)
        // Горловина переда: 7 см × 2,8 = 19,6 → 20 рядов, убавок 9, середина 35 - 18 = 17.
        assertEquals(151, b.front.startRow)
        assertEquals(17, b.front.centerBindOff)
        assertEquals(9, b.front.decreases)
        // Спинка: 8 рядов, 2 убавки, середина 31.
        assertEquals(163, b.back.startRow)
        assertEquals(31, b.back.centerBindOff)
        // Скос плеча в 4 приёма: 21 = 6 + 5 + 5 + 5.
        assertEquals(listOf(6, 5, 5, 5), b.slopeSteps)
        assertEquals(listOf(165, 167, 169), b.slopeRows)
        // Рукав: плечо 29 + 16 % = 33,64 см × 2 = 67,3 → 67; запястье 16 + 2 = 18 см × 2 = 36 → 37;
        // прибавок (67-37)/2 = 15. Длина рукава до подмышки 44 см × 2,8 = 123,2 → 124 ряда, окат сверху.
        val s = p.sleeve
        assertEquals(37, s.castOn)
        assertEquals(67, s.bicepsStitches)
        assertEquals(15, s.increases)
        assertEquals(125, s.capStart) // шов рукава 124 ряда = 44 см
        assertEquals(124 + s.capRows, s.totalRows)
        assertConsistent(p)
    }

    @Test
    fun `все размеры из таблицы и все посадки`() {
        for (sz in BODY_SIZES) for (ease in Ease.entries) for (shape in ShoulderShape.entries) {
            val i = SetInInput(
                g, sz.chestCm, ease, sz.lengthCm, sz.armholeCm, sz.shoulderCm, sz.neckWidthCm,
                Math.round(sz.neckWidthCm * 0.45 * 2) / 2.0, sz.sleeveCm, sz.bicepsCm, sz.wristCm,
                if (sz.chestCm < 70) 4.0 else 6.0, shape,
            )
            when (val r = SetInSweater.plan(i)) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> if (ease == Ease.STRAIGHT || ease == Ease.LOOSE) fail("${sz.title} $ease: ${r.errors}")
            }
        }
    }

    @Test
    fun `толстая и тонкая пряжа`() {
        for (gg in listOf(Gauge(12.0, 16.0), Gauge(14.0, 20.0), Gauge(26.0, 36.0), Gauge(30.0, 40.0))) {
            assertConsistent(ok(example.copy(gauge = gg)))
        }
    }

    @Test
    fun `прямые плечи`() {
        val p = ok(example.copy(shoulderShape = ShoulderShape.STRAIGHT))
        assertEquals(listOf(21), p.body.slopeSteps)
        assertTrue(p.body.slopeRows.isEmpty())
        assertConsistent(p)
    }

    @Test
    fun `порядок убавок оката - положе посередине`() {
        val kinds = ok(example).sleeve.capSteps.map { it.kind }
        if (CapKind.ONE_EVERY_4 in kinds) {
            assertTrue(kinds.first() != CapKind.ONE_EVERY_4 && kinds.last() != CapKind.ONE_EVERY_4)
        }
        val firstFour = kinds.indexOf(CapKind.ONE_EVERY_4)
        if (firstFour >= 0) assertTrue(kinds.drop(firstFour).dropWhile { it == CapKind.ONE_EVERY_4 }.none { it == CapKind.ONE_EVERY_4 })
    }

    @Test
    fun `высота оката около двух третей проймы`() {
        val p = ok(example)
        val ratio = p.sleeve.capRows / (p.body.armRows.toDouble())
        assertTrue(ratio in 0.5..0.95, "высота оката / пройма = $ratio")
    }

    @Test
    fun `первый ряд закрытия горловины не совпадает со скосом`() {
        val b = ok(example).body
        assertTrue(b.back.startRow !in b.slopeRows && b.front.startRow !in b.slopeRows)
    }

    @Test
    fun `ошибки сочетаний`() {
        assertTrue(SweaterFields.NECK_WIDTH in errors(example.copy(neckWidthCm = 36.0)), "горловина шире плеч")
        assertTrue(SweaterFields.BICEPS in errors(example.copy(bicepsCm = 10.0, wristCm = 20.0)), "плечо меньше запястья")
        assertTrue(
            SweaterFields.SHOULDER in errors(example.copy(shoulderCm = 60.0, chestCm = 80.0, ease = Ease.TIGHT)),
            "плечи шире груди",
        )
        assertTrue(SweaterFields.LENGTH in errors(example.copy(lengthCm = 25.0)), "длина меньше проймы с резинкой")
        assertTrue(SetInSweater.NECK_DEPTH in errors(example.copy(neckDepthCm = 21.0)), "горловина глубже проймы")
        assertTrue(SweaterFields.SLEEVE in errors(example.copy(sleeveCm = 12.0)), "рукав слишком короткий для прибавок")
    }

    @Test
    fun `форма принимает пример и пресеты`() {
        assertTrue(SetInSweater.calculate(SetInSweater.example) is Calc.Ok)
        val r = SetInSweater.calculate(SetInSweater.example + (SweaterFields.NECK_WIDTH to "40"))
        assertTrue(r is Calc.Invalid && SweaterFields.NECK_WIDTH in r.errors)
        assertEquals(BODY_SIZES.size, SetInSweater.presets.size)
    }
}
