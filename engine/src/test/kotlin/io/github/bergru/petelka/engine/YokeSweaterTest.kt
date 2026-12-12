// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.BODY_SIZES
import io.github.bergru.petelka.engine.knit.Ease
import io.github.bergru.petelka.engine.knit.SweaterFields
import io.github.bergru.petelka.engine.knit.YokeInput
import io.github.bergru.petelka.engine.knit.YokePlan
import io.github.bergru.petelka.engine.knit.YokeSweater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class YokeSweaterTest {
    private val g = Gauge(22.0, 30.0)
    private val womanM = YokeInput(g, 96.0, Ease.STRAIGHT, 61.0, 22.0, 51.0, 44.0, 29.0, 16.0, rounds = 3)

    private fun ok(i: YokeInput): YokePlan = when (val r = YokeSweater.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun errors(i: YokeInput): Map<String, String> = when (val r = YokeSweater.plan(i)) {
        is Calc.Ok -> fail("ожидалась ошибка")
        is Calc.Invalid -> r.errors
    }

    private fun assertConsistent(p: YokePlan, gauge: Gauge = g) {
        assertEquals(p.input.rounds, p.rounds.size)
        assertEquals(p.castOn, p.rounds.first().from)
        p.rounds.zipWithNext().forEach { (a, b) ->
            assertEquals(a.to, b.from, "круги прибавок идут подряд по числу петель")
            assertTrue(b.row > a.row)
        }
        p.rounds.forEach {
            assertEquals(it.from + it.add, it.to)
            assertTrue(it.add >= 1 && it.add <= it.from / 2, "каждая часть не короче 2 петель")
            assertEquals(it.from, splitEvenly(it.from, it.add).sum(), "части по кругу дают ровно все петли")
        }
        assertTrue(p.rounds.first().row > p.neckRibRows && p.rounds.last().row < p.yokeRows)
        assertEquals(2 * p.bodyPart + 2 * p.sleevePart, p.totalAtEnd, "части кокетки = петли в конце")
        assertEquals(p.bodyStitches, 2 * p.bodyPart + 2 * p.underarm, "корпус = перед + спинка + подрезы")
        assertEquals(p.bodyStitches, 2 * p.halfChest)
        assertEquals(p.sleeveStart, p.sleevePart + p.underarm)
        assertEquals(p.sleeveStart - 2 * p.sleeveDecRows.size, p.sleeveEnd, "убавки рукава сходятся")
        val r = YokeSweater.result(p)
        assertEquals(p.totalAtEnd.toString(), r.tables.first().rows.last().cells[3])
        val bodyRows = p.yokeRows + p.bodyStraightRows + p.hemRows
        assertTrue(Math.abs(gauge.cmOfRows(bodyRows) - p.input.lengthCm) < 1.2)
        assertTrue(r.fabricAreaCm2!! > 0)
    }

    @Test
    fun `женский 48 прямой считается как вручную`() {
        val p = ok(womanM)
        // H = 116, u = round(0,04 × 232) = 9; спинка 107, рукав 74 − 9 = 65; T = 214 + 130 = 344
        // набор 112; r = (344/112)^(1/3) = 1,453: круг 1: +51 (112 → 163), круг 2: +74 (163 → 237), круг 3: +107 (→ 344)
        assertEquals(112, p.castOn)
        assertEquals(9, p.underarm)
        assertEquals(107, p.bodyPart)
        assertEquals(65, p.sleevePart)
        assertEquals(344, p.totalAtEnd)
        assertEquals(listOf(51, 74, 107), p.rounds.map { it.add })
        // глубина 22 см × 3 = 66 рядов, резинка 6: круги в рядах 6 + 60·j/4 = 21, 36, 51
        assertEquals(listOf(21, 36, 51), p.rounds.map { it.row })
        assertConsistent(p)
    }

    @Test
    fun `распределение с остатком`() {
        // 163 петли, +74: 163 = 74 × 2 + 15 → 15 частей по 3 и 59 частей по 2
        assertEquals(listOf(3, 2), splitEvenly(163, 74).distinct())
        assertEquals(15, splitEvenly(163, 74).count { it == 3 })
    }

    @Test
    fun `три и четыре круга для всех размеров`() {
        for (s in BODY_SIZES) for (rounds in listOf(3, 4)) {
            val i = YokeInput(g, s.chestCm, Ease.STRAIGHT, s.lengthCm, s.armholeCm + 1, s.neckCm, s.sleeveCm, s.bicepsCm, s.wristCm, rounds)
            when (val r = YokeSweater.plan(i)) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> fail("${s.title}, $rounds круга: ${r.errors}")
            }
        }
    }

    @Test
    fun `толстая и тонкая пряжа и все фасоны`() {
        for (gauge in listOf(Gauge(14.0, 20.0), Gauge(30.0, 42.0))) for (e in Ease.entries) {
            when (val r = YokeSweater.plan(womanM.copy(gauge = gauge, ease = e, rounds = 4))) {
                is Calc.Ok -> assertConsistent(r.value, gauge)
                is Calc.Invalid -> assertTrue(r.errors.values.all { it.isNotBlank() })
            }
        }
    }

    @Test
    fun `полный перебор размеров, фасонов и плотностей без мусора`() {
        val gauges = listOf(Gauge(22.0, 30.0), Gauge(14.0, 20.0), Gauge(30.0, 42.0), Gauge(10.0, 14.0), Gauge(40.0, 56.0))
        var okCount = 0
        for (s in BODY_SIZES) for (e in Ease.entries) for (gauge in gauges) for (rounds in listOf(3, 4)) {
            val i = YokeInput(gauge, s.chestCm, e, s.lengthCm, s.armholeCm + 1, s.neckCm, s.sleeveCm, s.bicepsCm, s.wristCm, rounds)
            when (val r = YokeSweater.plan(i)) {
                is Calc.Ok -> {
                    okCount++
                    assertConsistent(r.value, gauge)
                    val res = YokeSweater.result(r.value)
                    (res.steps.map { it.text } + res.notes).forEach {
                        assertTrue("NaN" !in it && "Infinity" !in it && "null" !in it, "мусор в «$it»")
                    }
                    assertTrue(res.fabricAreaCm2!! > 0)
                }
                is Calc.Invalid -> assertTrue(r.errors.isNotEmpty() && r.errors.values.all { it.isNotBlank() })
            }
        }
        assertTrue(okCount > 150, "расчётов слишком мало: $okCount")
    }

    @Test
    fun `выкройка кокетки, верх по набору`() {
        val p = ok(womanM)
        val region = YokeSweater.result(p).schematics.first().regions.last()
        val maxY = region.outline.maxOf { it.y }
        val topEdge = region.outline.filter { it.y == maxY }
        // верх перед/спинка: доля набора 112 × 107/344 петель при 2,2 п/см
        assertEquals(112 * 107 / 344.0 / 2.2, topEdge.maxOf { it.x } - topEdge.minOf { it.x }, 0.01)
    }

    @Test
    fun `слишком узкая горловина`() {
        assertTrue(SweaterFields.NECK in errors(womanM.copy(neckCm = 40.0)))
    }

    @Test
    fun `ошибки ввода`() {
        assertTrue(SweaterFields.NECK in errors(womanM.copy(neckCm = 100.0)))
        assertTrue(SweaterFields.WRIST in errors(womanM.copy(wristCm = 40.0)))
        assertTrue(SweaterFields.SLEEVE in errors(womanM.copy(sleeveCm = 90.0)))
        assertTrue(SweaterFields.ARMHOLE in errors(womanM.copy(armholeCm = 3.0)))
        assertTrue(SweaterFields.LENGTH in errors(womanM.copy(lengthCm = 25.0, armholeCm = 24.0)))
    }

    @Test
    fun `форма считает пример и пустые поля`() {
        assertTrue(YokeSweater.calculate(YokeSweater.example) is Calc.Ok)
        val e = YokeSweater.calculate(mapOf(Inputs.STITCHES to "22", Inputs.ROWS to "30"))
        assertTrue(e is Calc.Invalid && SweaterFields.CHEST in e.errors)
    }
}
