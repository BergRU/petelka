// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.knit.FOOT_SIZES
import io.github.bergru.petelka.engine.knit.HeelType
import io.github.bergru.petelka.engine.knit.Rib
import io.github.bergru.petelka.engine.knit.SockFit
import io.github.bergru.petelka.engine.knit.SockInput
import io.github.bergru.petelka.engine.knit.SockPlan
import io.github.bergru.petelka.engine.knit.Socks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class SocksTest {
    private val g = Gauge(22.0, 30.0)
    private val adult38 = SockInput(g, girthCm = 22.0, footCm = 24.0, legCm = 11.0, cuffCm = 4.0)

    private fun ok(input: SockInput): SockPlan = when (val r = Socks.plan(input)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun assertConsistent(p: SockPlan) {
        assertEquals(0, p.stitches % 4, "кратно 4")
        assertEquals(p.stitches / 2, p.half)
        assertEquals(8, p.toe.finalStitches, "мысок сходится к 8 петлям")
        assertEquals(p.stitches - 8, -p.toe.steps.sumOf { it.change }, "убавки мыска сходятся")
        assertTrue(p.footPlain >= 0)
        assertEquals(p.totalRows, p.cuffRows + p.legRows + p.heelRowCount + p.footPlain + p.toe.rows, "ряды сходятся")
        assertEquals(p.cuffRows + p.legRows + 1, p.heelStart)
        assertEquals(p.footStart, p.heelRows.last().row + 1)
        assertTrue(p.heelRows.zipWithNext().all { (a, b) -> b.row == a.row + 1 }, "ряды пятки подряд")
        if (p.input.heel == HeelType.FLAP) {
            assertEquals(0, p.gussetDecrease % 2, "убавки клиньев парами")
            assertTrue(p.gussetDecrease >= 0)
            assertEquals(p.stitches, p.heelRows.last().stitches, "после клиньев петель столько же, сколько было")
            assertEquals(p.half - 2 * p.side, p.middle, "после подрезания остаётся середина")
            assertEquals(0, p.flapRows % 2)
        } else {
            assertEquals(p.half, p.heelRows.last().stitches, "последний ряд бумеранга — вся подошва")
            assertEquals(p.middle, p.heelRows[p.side - 1].stitches, "самый короткий ряд — середина")
        }
        val r = Socks.result(p)
        assertTrue(r.fabricAreaCm2!! > 0)
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
    }

    @Test
    fun `носок 38 размера со стенкой считается как вручную`() {
        val p = ok(adult38)
        // 22 см × 0,9 × 2,2 п/см = 43,56 → ближайшее кратное 4 = 44; подошва 22.
        assertEquals(44, p.stitches)
        assertEquals(12, p.cuffRows)          // 4 см × 3 р/см
        assertEquals(33, p.legRows)           // 11 см × 3
        assertEquals(46, p.heelStart)
        // стенка: ширина 10 см × 0,7 = 7 см = 21 ряд → чётное 22; середина 22/3 ≈ 8, по краям 7
        assertEquals(22, p.flapRows)
        assertEquals(8, p.middle)
        assertEquals(7, p.side)
        // по краю стенки 22/2+1 = 12; лишних петель 8 + 22 + 2 − 22 = 10 → 5 убавок
        assertEquals(12, p.pickup)
        assertEquals(10, p.gussetDecrease)
        // мысок: (44 − 8) / 4 = 9 убавок, 5 из них через круг → 14 рядов
        assertEquals(14, p.toe.rows)
        assertEquals(5, p.toe.spaced)
        // носок на 0,7 см короче стопы: (24 − 0,7 − 14/3) см ≈ 18,6 см = 56 рядов;
        // пятка вдоль стопы 14 + 10 = 24 → гладь 32
        assertEquals(32, p.footPlain)
        assertEquals(137, p.totalRows)
        assertConsistent(p)
    }

    @Test
    fun `бумеранг не меняет число петель и сходится`() {
        val p = ok(adult38.copy(heel = HeelType.BOOMERANG))
        // пятка вдоль стопы как у стенки: 24 ряда → в одну сторону 12, середина 22 − 12 = 10 (чётное)
        assertEquals(10, p.middle)
        assertEquals(12, p.side)
        assertEquals(24, p.heelRowCount)
        // стопа та же, что у пятки со стенкой
        assertEquals(ok(adult38).footPlain, p.footPlain)
        assertConsistent(p)
    }

    @Test
    fun `все размеры обуви и обе пятки считаются`() {
        for (size in FOOT_SIZES) for (heel in HeelType.entries) for (fit in SockFit.entries) {
            val input = SockInput(g, size.girthCm, size.lengthCm, 8.0, 3.0, fit, Rib.RIB_1X1, heel)
            when (val r = Socks.plan(input)) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> fail("размер ${size.shoe}/$heel: $r")
            }
        }
    }

    @Test
    fun `тонкая и толстая пряжа`() {
        for ((st, rw) in listOf(32.0 to 44.0, 28.0 to 38.0, 16.0 to 22.0, 14.0 to 20.0)) for (heel in HeelType.entries) {
            when (val r = Socks.plan(SockInput(Gauge(st, rw), 22.0, 24.0, 10.0, 4.0, heel = heel))) {
                is Calc.Ok -> assertConsistent(r.value)
                is Calc.Invalid -> assertTrue(r.errors.keys.all { it == Socks.FOOT || it == Socks.GIRTH }, "ошибка по полю: ${r.errors}")
            }
        }
    }

    @Test
    fun `следки без паголенка и самый маленький носок`() {
        assertConsistent(ok(SockInput(g, 10.0, 9.0, 0.0, 1.0)))
        assertConsistent(ok(SockInput(Gauge(30.0, 40.0), 35.0, 34.0, 60.0, 15.0)))
    }

    @Test
    fun `слишком короткая стопа даёт понятную ошибку у поля длины`() {
        val r = Socks.plan(adult38.copy(footCm = 9.0))
        assertTrue(r is Calc.Invalid)
        val msg = r.errors[Socks.FOOT]
        assertTrue(msg != null && "не хватает места" in msg, "$msg")
    }

    @Test
    fun `слишком мало петель — ошибка у поля обхвата`() {
        val r = Socks.plan(SockInput(Gauge(8.0, 10.0), 10.0, 12.0, 5.0, 2.0))
        assertTrue(r is Calc.Invalid)
        assertTrue(Socks.GIRTH in r.errors)
    }

    @Test
    fun `длина стопы у обеих пяток совпадает`() {
        for (size in FOOT_SIZES) {
            val a = Socks.plan(SockInput(g, size.girthCm, size.lengthCm, 8.0, 3.0, heel = HeelType.FLAP))
            val b = Socks.plan(SockInput(g, size.girthCm, size.lengthCm, 8.0, 3.0, heel = HeelType.BOOMERANG))
            if (a is Calc.Ok && b is Calc.Ok) {
                // ряды от начала пятки до начала мыска (вдоль стопы) совпадают
                val fa = a.value.heelRowCount - a.value.flapRows + a.value.footPlain
                val fb = b.value.heelRowCount + b.value.footPlain
                assertEquals(fa, fb, "размер ${size.shoe}")
                assertEquals(0, b.value.middle % 2)
            }
        }
    }

    @Test
    fun `таблица размеров стопы растёт с размером без повторов`() {
        FOOT_SIZES.zipWithNext().forEach { (a, b) ->
            assertTrue(b.lengthCm > a.lengthCm, "длина ${a.shoe}→${b.shoe}")
            assertTrue(b.girthCm > a.girthCm, "обхват ${a.shoe}→${b.shoe}: ${a.girthCm}, ${b.girthCm}")
        }
    }

    @Test
    fun `склонения и номера рядов в текстах`() {
        val bad = Regex("""(?<!последних )(\d+) (петель|петли|петля)""")
        for (heel in HeelType.entries) for (size in listOf(FOOT_SIZES.first(), FOOT_SIZES[10], FOOT_SIZES.last())) {
            val plan = ok(SockInput(g, size.girthCm, size.lengthCm, 0.0, 1.0, heel = heel))
            val r = Socks.result(plan)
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
    fun `пример считается и изделие готово`() {
        assertTrue(Socks.calculate(Socks.example) is Calc.Ok)
        assertTrue(Socks.ready)
    }
}
