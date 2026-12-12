// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.CROCHET_SOCK_SIZES
import io.github.bergru.petelka.engine.crochet.CrochetSocks
import io.github.bergru.petelka.engine.crochet.SockFit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class CrochetSocksTest {
    private fun values(raw: Map<String, String>) = Values(raw, CrochetSocks.inputs.associateBy { it.id })

    private fun calc(vararg over: Pair<String, String>): CrochetSocks.Calculated {
        val raw = CrochetSocks.example + over
        assertTrue(validateInputs(CrochetSocks.inputs, raw).isEmpty(), "ввод должен быть допустимым")
        return when (val r = CrochetSocks.plan(values(raw))) {
            is Calc.Ok -> r.value
            is Calc.Invalid -> fail("ожидался расчёт: ${r.errors}")
        }
    }

    private fun check(c: CrochetSocks.Calculated) {
        val p = c.plan
        assertEquals(0, p.stitches % 4)
        val toe = CrochetSocks.toeStitches(p)
        assertEquals(12, toe.first())
        assertEquals(p.stitches, toe.last(), "мысок дорос до обхвата")
        assertTrue(toe.zipWithNext().all { (a, b) -> b - a == 4 }, "по 4 прибавки")
        assertEquals(p.lastRound, CrochetSocks.mainRoundsOf(p).size)
        assertEquals(p.toeRows + p.footRows + 1, p.holeRound)
        assertEquals(p.holeRound + 1, p.legFirstRound)
        assertEquals(p.lastRound, p.holeRound + p.legPlainRows + p.cuffRows)
        assertEquals(p.stitches + 2, p.heelStitches)
        assertEquals(p.heelStitches - 4 * c.heel.decreaseRounds, p.heelFinalStitches, "убавки пятки сходятся")
        assertEquals(1 + p.heelTipRows, CrochetSocks.heelRoundsOf(c).size)
        assertEquals(p.heelFinalStitches, CrochetSocks.heelRoundsOf(c).last())
        c.heel.rounds.filter { it.decreasing }.forEach { assertEquals(it.before, 2 * (4 + it.plain)) }
        assertTrue(p.footRows >= 1)
        assertTrue(CrochetSocks.result(c).steps.none { "рядов" in it.text }, "в круговом вязании — круги")
        CrochetSocks.result(c).steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
    }

    @Test
    fun `носок 38 размера считается как вручную`() {
        // 28 п/10 см → 2,8 п/см; 30 кр/10 см → 3 кр/см. Стопа 24, обхват 22, паголенок 14, край 3.
        // Обхват: 22 × 0,95 × 2,8 = 58,5 → кратно 4 → 60. Мысок: (60 − 8)/4 = 13 кругов (12, 16 … 60).
        // Пятка: 62 петли (60 + 2), цель 21,4/4 = 5,4 см = 16 кругов; убавок (62 − 6)/4 = 14, из них 2 через круг
        // → 14 + 2 = 16 кругов убавок и ещё круг набора = 17.
        // До окошка: (24 − 17/3) × 3 = 55 кругов, стопа без мыска 55 − 13 = 42, окошко — круг 56.
        // Паголенок 14 × 3 = 42 круга, край 9, паголенок без края 33; последний круг 55 + 1 + 42 = 98.
        val c = calc()
        val p = c.plan
        assertEquals(60, p.stitches)
        assertEquals(13, p.toeRows)
        assertEquals(62, p.heelStitches)
        assertEquals(14, c.heel.decreaseRounds)
        assertEquals(2, c.heel.spaced)
        assertEquals(16, p.heelTipRows)
        assertEquals(17, p.heelRows)
        assertEquals(6, p.heelFinalStitches)
        assertEquals(42, p.footRows)
        assertEquals(56, p.holeRound)
        assertEquals(33, p.legPlainRows)
        assertEquals(9, p.cuffRows)
        assertEquals(98, p.lastRound)
        check(c)
    }

    @Test
    fun `площадь складывается из кругов`() {
        val c = calc()
        val sum = (CrochetSocks.mainRoundsOf(c.plan) + CrochetSocks.heelRoundsOf(c)).sum() / 2.8 / 3.0
        assertEquals(sum, CrochetSocks.result(c).fabricAreaCm2!!, 1e-6)
    }

    @Test
    fun `все размеры обуви и посадки сходятся`() {
        for (size in CROCHET_SOCK_SIZES) for (fit in SockFit.entries) for (gauge in listOf("20" to "20", "28" to "30", "40" to "44")) {
            check(
                calc(
                    Inputs.STITCHES to gauge.first, Inputs.ROWS to gauge.second,
                    CrochetSocks.FOOT to "${size.footCm}", CrochetSocks.GIRTH to "${size.girthCm}",
                    CrochetSocks.LEG to "${size.legCm}", CrochetSocks.CUFF to "${size.cuffCm}", CrochetSocks.FIT to fit.name,
                ),
            )
        }
    }

    @Test
    fun `следки и гольфы`() {
        check(calc(CrochetSocks.LEG to "2", CrochetSocks.CUFF to "1"))
        check(calc(CrochetSocks.LEG to "40", CrochetSocks.CUFF to "10"))
    }

    @Test
    fun `стопа короче мыска с пяткой — ошибка сочетания`() {
        val r = CrochetSocks.calculate(CrochetSocks.example + (CrochetSocks.FOOT to "10") + (CrochetSocks.GIRTH to "32"))
        assertTrue(r is Calc.Invalid && GENERAL_ERROR in r.errors, "$r")
    }

    @Test
    fun `край выше паголенка — ошибка поля`() {
        val r = CrochetSocks.calculate(CrochetSocks.example + (CrochetSocks.LEG to "2") + (CrochetSocks.CUFF to "5"))
        assertTrue(r is Calc.Invalid && CrochetSocks.CUFF in r.errors, "$r")
    }

    @Test
    fun `ошибки ввода привязаны к полям`() {
        val r = CrochetSocks.calculate(CrochetSocks.example + (CrochetSocks.FOOT to "") + (CrochetSocks.GIRTH to "5"))
        assertTrue(r is Calc.Invalid && CrochetSocks.FOOT in r.errors && CrochetSocks.GIRTH in r.errors)
    }

    @Test
    fun `слишком мелкая мерка при толстой пряже — предупреждение`() {
        // 0,5 п/см: обхват 10 × 0,95 × 0,5 = 4,75 петли, минимум 16
        val c = calc(Inputs.STITCHES to "5", Inputs.ROWS to "6", CrochetSocks.FOOT to "22", CrochetSocks.GIRTH to "10", CrochetSocks.LEG to "6", CrochetSocks.CUFF to "2")
        assertEquals(16, c.plan.stitches)
        assertTrue(CrochetSocks.result(c).notes.any { "тонкую пряжу" in it })
        assertTrue(CrochetSocks.result(calc()).notes.none { "тонкую пряжу" in it })
    }
}
