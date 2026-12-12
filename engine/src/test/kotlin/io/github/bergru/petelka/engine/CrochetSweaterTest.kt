// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.CrochetSweater
import io.github.bergru.petelka.engine.crochet.CrochetSweaterInput
import io.github.bergru.petelka.engine.crochet.CrochetSweaterPlan
import io.github.bergru.petelka.engine.crochet.SweaterHem
import io.github.bergru.petelka.engine.crochet.SweaterStitch
import io.github.bergru.petelka.engine.knit.BODY_SIZES
import io.github.bergru.petelka.engine.knit.Ease
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

class CrochetSweaterTest {
    private val g = Gauge(15.0, 8.0)
    private val adultM = CrochetSweaterInput(
        g, SweaterStitch.DC, SweaterHem.RELIEF, Ease.STRAIGHT,
        chestCm = 96.0, lengthCm = 60.0, sleeveCm = 44.0, wristCm = 16.0, neckCm = 22.0, hemCm = 6.0,
    )

    private fun ok(i: CrochetSweaterInput): CrochetSweaterPlan = when (val r = CrochetSweater.plan(i)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun errors(i: CrochetSweaterInput): Map<String, String> =
        assertIs<Calc.Invalid>(CrochetSweater.plan(i)).errors

    private fun assertConsistent(p: CrochetSweaterPlan) {
        val i = p.input
        val perCm = i.gauge.stitchesPerCm
        // цепочка = петли по ширине + подъём
        val lift = if (i.hem == SweaterHem.SC) 1 else i.stitch.lift
        assertEquals(p.bodyStitches + lift, p.bodyChain)
        assertEquals(p.cuffStitches + lift, p.sleeveChain)
        assertEquals(0, p.bodyStitches % 2)
        assertEquals(0, p.cuffStitches % 2)
        assertEquals(0, p.topStitches % 2)
        // плечи и вырез складываются в ширину
        assertEquals(p.bodyStitches, 2 * p.shoulderStitches + p.neckStitches)
        // прибавки сходятся: каждая даёт +2, в конце ширина верха
        assertEquals((p.topStitches - p.cuffStitches) / 2, p.increases.sumOf { it.perEdge })
        assertEquals(p.topStitches, p.increases.last().stitches)
        var prev = p.cuffStitches
        p.increases.forEach { assertEquals(prev + 2 * it.perEdge, it.stitches); prev = it.stitches }
        assertTrue(p.increases.map { it.row }.zipWithNext().all { (a, b) -> b - a >= 2 }, "прибавки не чаще чем через ряд")
        assertTrue(p.increases.first().row > p.cuffHemRows, "прибавки после манжеты")
        assertTrue(p.increases.last().row <= p.totalSleeveRows)
        // ширина рукава вверху = 2 × глубина проймы (с точностью до одной петли)
        assertTrue(abs(p.topWidthCm - 2 * p.armholeCm) <= 1.0 / perCm, "верх рукава ${p.topWidthCm} vs ${2 * p.armholeCm}")
        // ряды = высоты (с точностью до одного ряда)
        val rowH = 1.0 / i.gauge.rowsPerCm
        assertTrue(abs(p.bodyRows * rowH - (i.lengthCm - i.hemCm)) <= rowH)
        assertEquals(p.hemRows + p.bodyRows, p.totalBodyRows)
        assertEquals(p.totalBodyRows - p.neckDropRows, p.splitAfterRow)
        assertTrue(abs(p.sleeveMainRows * rowH - (p.sleevePieceCm - p.cuffHemCm)) <= rowH)
        assertEquals(p.cuffHemRows + p.sleeveMainRows, p.totalSleeveRows)
        // результат цельный, термины есть
        val r = CrochetSweater.result(p)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        assertEquals(3, r.schematics.size)
        assertTrue(r.fabricAreaCm2!! > 0)
        val rows = r.tables.single().rows.mapNotNull { it.row }
        assertTrue(rows.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `взрослый M считается как вручную`() {
        val p = ok(adultM)
        // запас 10 %: 9,6 см; ширина детали (96+9,6)/2 = 52,8 см × 1,5 п/см = 79,2 → чётное 80; цепочка 80+2 = 82
        assertEquals(80, p.bodyStitches)
        assertEquals(82, p.bodyChain)
        // пройма 0,19 × 105,6 = 20,06 см; верх рукава 40,13 × 1,5 = 60,2 → 60
        assertEquals(60, p.topStitches)
        // горловина 22 × 1,5 = 33 → чётное 34 п.; плечо (80−34)/2 = 23 п.
        // проём: 2 × 22 + 2 × 6 (вырез) = 56 см, не меньше 50 — голова пройдёт
        assertEquals(34, p.neckStitches)
        assertEquals(23, p.shoulderStitches)
        // низ 6 см × 0,8 = 4,8 → 5 р.; до плеча 54 × 0,8 = 43,2 → 43 р.; всего 48
        assertEquals(5, p.hemRows)
        assertEquals(43, p.bodyRows)
        assertEquals(48, p.totalBodyRows)
        // вырез 10 % от 60 = 6 см = 5 р.; делим после ряда 43
        assertEquals(5, p.neckDropRows)
        assertEquals(43, p.splitAfterRow)
        // манжета (16+5) × 1,5 = 31,5 → 32 п.; 14 прибавок по 2 до 60
        assertEquals(32, p.cuffStitches)
        assertEquals(14, p.increases.size)
        assertTrue(p.increases.all { it.perEdge == 1 })
        // деталь рукава = внутренний шов 44 см; полотно (44−6) × 0,8 = 30,4 → 30 р.; всего 35 р.
        assertEquals(30, p.sleeveMainRows)
        assertEquals(35, p.totalSleeveRows)
        // 14 прибавок на 30 рядов: ряд j = 5 + round((j − 0,5) × 30/14); первая 5+1 = 6, последняя 5+29 = 34
        assertEquals(6, p.increases.first().row)
        assertEquals(34, p.increases.last().row)
        assertConsistent(p)
    }

    @Test
    fun `полустолбик и ряды сбн меняют подъём`() {
        val p = ok(adultM.copy(stitch = SweaterStitch.HDC, hem = SweaterHem.SC))
        assertEquals(p.bodyStitches + 1, p.bodyChain)
        assertTrue(p.hemRows > 5, "ряды сбн ниже — их больше")
        assertConsistent(p)
        val h = ok(adultM.copy(stitch = SweaterStitch.HDC))
        assertEquals(h.bodyStitches + 1, h.bodyChain)
        assertConsistent(h)
    }

    @Test
    fun `все пресеты считаются, а при сбое ошибка понятная и по полю`() {
        val gauges = listOf(Gauge(15.0, 8.0), Gauge(7.0, 4.0), Gauge(30.0, 20.0), Gauge(18.0, 10.0))
        var okCount = 0
        for (preset in CrochetSweater.presets) for (gg in gauges) for (ease in Ease.entries.filter { it != Ease.TIGHT }) for (hem in SweaterHem.entries) {
            val v = preset.values
            val i = CrochetSweaterInput(
                gg, SweaterStitch.DC, hem, ease,
                v[CrochetSweater.CHEST]!!.let { parseNumber(it)!! }, v[CrochetSweater.LENGTH]!!.let { parseNumber(it)!! },
                v[CrochetSweater.SLEEVE]!!.let { parseNumber(it)!! }, v[CrochetSweater.WRIST]!!.let { parseNumber(it)!! },
                v[CrochetSweater.NECK]!!.let { parseNumber(it)!! }, v[CrochetSweater.HEM]!!.let { parseNumber(it)!! },
            )
            when (val r = CrochetSweater.plan(i)) {
                is Calc.Ok -> { assertConsistent(r.value); okCount++ }
                is Calc.Invalid -> assertTrue(r.errors.values.all { it.isNotBlank() }, "${preset.title}: пустая ошибка")
            }
        }
        assertTrue(okCount > 0)
        // на основной плотности из примера все размеры при посадках «Прямой» и «Свободный» считаются
        for (preset in CrochetSweater.presets) for (ease in listOf(Ease.STRAIGHT, Ease.LOOSE)) {
            val values = CrochetSweater.defaults() + CrochetSweater.example + preset.values + (CrochetSweater.FIT to ease.name)
            assertIs<Calc.Ok<PatternResult>>(CrochetSweater.calculate(values), "${preset.title} / $ease")
        }
    }

    @Test
    fun `толстая и тонкая пряжа`() {
        val thick = ok(adultM.copy(gauge = Gauge(7.0, 4.0)))
        val thin = ok(adultM.copy(gauge = Gauge(30.0, 20.0)))
        assertConsistent(thick)
        assertConsistent(thin)
        assertTrue(thin.bodyStitches > 3 * thick.bodyStitches)
    }

    @Test
    fun `ошибки сочетаний`() {
        assertTrue(CrochetSweater.NECK in errors(adultM.copy(neckCm = 34.0, chestCm = 60.0, lengthCm = 40.0, sleeveCm = 30.0, wristCm = 12.0)))
        assertTrue(CrochetSweater.WRIST in errors(adultM.copy(wristCm = 30.0, chestCm = 60.0, lengthCm = 40.0, sleeveCm = 30.0, neckCm = 20.0)))
        assertTrue(CrochetSweater.SLEEVE in errors(adultM.copy(sleeveCm = 15.0)))
        assertTrue(CrochetSweater.LENGTH in errors(adultM.copy(lengthCm = 30.0)))
        assertTrue(GENERAL_ERROR in errors(adultM.copy(gauge = Gauge(15.0, 1.0))))
    }

    @Test
    fun `пресеты берут рукав из таблицы и горловину, в которую пройдёт голова`() {
        for (size in BODY_SIZES) {
            val preset = CrochetSweater.presets.first { it.title == size.title }
            val v = preset.values
            assertEquals(size.sleeveCm, parseNumber(v[CrochetSweater.SLEEVE]!!)!!, 0.001, size.title)
            val neck = parseNumber(v[CrochetSweater.NECK]!!)!!
            val length = parseNumber(v[CrochetSweater.LENGTH]!!)!!
            val opening = 2 * neck + 2 * (length * 0.1).coerceIn(4.0, 8.0)
            assertTrue(opening >= (0.38 * size.chestCm + 18).coerceIn(38.0, 50.0), "${size.title}: проём $opening")
            if (size.chestCm >= 88) assertTrue(opening >= 50.0, "${size.title}: взрослому проём не меньше 50 см")
        }
    }

    @Test
    fun `слишком узкая горловина — ошибка с нужной шириной`() {
        // 2 × 16 + 2 × 6 = 44 < 50
        val e = errors(adultM.copy(neckCm = 16.0))[CrochetSweater.NECK]
        assertTrue(e != null && "не меньше 19 см" in e, "ошибка: $e")
    }

    @Test
    fun `форма отдаёт ошибки по полям и считает пример`() {
        assertIs<Calc.Ok<PatternResult>>(CrochetSweater.calculate(CrochetSweater.defaults() + CrochetSweater.example))
        val bad = assertIs<Calc.Invalid>(CrochetSweater.calculate(CrochetSweater.defaults() + CrochetSweater.example + (CrochetSweater.CHEST to "")))
        assertTrue(CrochetSweater.CHEST in bad.errors)
    }
}
