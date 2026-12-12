// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.CROCHET_MITTEN_SIZES
import io.github.bergru.petelka.engine.crochet.CrochetMittens
import io.github.bergru.petelka.engine.crochet.MittenFit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class CrochetMittensTest {
    private fun values(raw: Map<String, String>) = Values(raw, CrochetMittens.inputs.associateBy { it.id })

    private fun calc(vararg over: Pair<String, String>): CrochetMittens.Calculated {
        val raw = CrochetMittens.example + over
        assertTrue(validateInputs(CrochetMittens.inputs, raw).isEmpty(), "ввод должен быть допустимым")
        return when (val r = CrochetMittens.plan(values(raw))) {
            is Calc.Ok -> r.value
            is Calc.Invalid -> fail("ожидался расчёт: ${r.errors}")
        }
    }

    private fun check(c: CrochetMittens.Calculated) {
        val p = c.plan
        assertEquals(0, p.stitches % 4)
        assertEquals(p.stitches, CrochetMittens.roundsOf(c).first())
        // круги идут подряд: манжета, ладонь, окошко, ладонь, кончик
        assertEquals(p.lastRound, CrochetMittens.roundsOf(c).size, "число кругов")
        assertEquals(p.holeRound, p.cuffRows + p.palmRows + 1)
        assertEquals(p.firstTipRound, p.holeRound + p.plainRows + 1)
        assertEquals(p.lastRound - p.firstTipRound + 1, p.tipRows)
        assertEquals(p.stitches - 4 * c.tip.decreaseRounds, p.tipFinalStitches, "убавки сходятся")
        assertEquals(p.tipFinalStitches, CrochetMittens.roundsOf(c).last())
        // палец: 2h + 2 петли, круги сходятся
        assertEquals(2 * p.holeChain + 2, p.thumbStitches)
        assertEquals(p.thumbRows, CrochetMittens.thumbRoundsOf(c).size)
        assertEquals(p.thumbFinalStitches, CrochetMittens.thumbRoundsOf(c).last())
        assertTrue(p.plainRows >= 1 && p.thumbPlainRows >= 0)
        // в каждом круге убавок: 2 угла × (4 петли в убавках + сбн между ними) = петель до круга
        c.tip.rounds.filter { it.decreasing }.forEach { assertEquals(it.before, 2 * (4 + it.plain)) }
        // зеркальная варежка: отверстия у противоположных краёв одного слоя
        assertEquals(p.stitches / 2 - p.holeChain, p.holeShift + p.mirrorShift, "сбн до цепочки у пары")
        assertTrue(p.mirrorShift >= p.holeShift, "зеркальное отверстие не пересекает угол")
        val r = CrochetMittens.result(c)
        assertTrue(r.steps.none { "рядов" in it.text || "ряд " in it.text }, "в круговом вязании — круги")
        r.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
    }

    @Test
    fun `женская варежка считается как вручную`() {
        // 22 п/10 см → 2,2 п/см; 24 кр/10 см → 2,4 кр/см.
        // Обхват: 20 × 1,05 × 2,2 = 46,2 → кратно 4 → 48 петель.
        // Палец: 6,5 × 0,9 × 2,2 = 12,9; h = (12,9 − 2)/2 = 5,4 → 5 в. п.; петель 2·5 + 2 = 12.
        // Манжета 7 × 2,4 = 16,8 → 17 кругов. Ладонь 18,5 × 2,4 = 44,4 → 44 круга; до развилки 6 × 2,4 = 14.
        // Кончик: 48 → 8, убавок 10 кругов (по 4); целевая высота 21,8/6 = 3,6 см = 9 кругов → без «через круг» → 10.
        // Над отверстием 44 − 10 − 14 − 1 = 19 кругов. Окошко: круг 17 + 14 + 1 = 32; кончик с 52 по 61.
        val c = calc()
        val p = c.plan
        assertEquals(48, p.stitches)
        assertEquals(5, p.holeChain)
        assertEquals(12, p.thumbStitches)
        assertEquals(17, p.cuffRows)
        assertEquals(14, p.palmRows)
        assertEquals(32, p.holeRound)
        assertEquals(19, p.plainRows)
        assertEquals(52, p.firstTipRound)
        assertEquals(61, p.lastRound)
        assertEquals(10, p.tipRows)
        assertEquals(8, p.tipFinalStitches)
        // палец: 12 → 8 одним кругом убавок; всего 16 кругов (6,5 × 2,4 = 15,6)
        assertEquals(1, p.thumbTipRows)
        assertEquals(16, p.thumbRows)
        assertEquals(14, p.thumbPlainRows)
        check(c)
    }

    @Test
    fun `площадь складывается из кругов`() {
        val c = calc()
        val r = CrochetMittens.result(c)
        val sum = (CrochetMittens.roundsOf(c) + CrochetMittens.thumbRoundsOf(c)).sum() / 2.2 / 2.4
        assertEquals(sum, r.fabricAreaCm2!!, 1e-6)
    }

    @Test
    fun `все размеры и посадки сходятся`() {
        for (size in CROCHET_MITTEN_SIZES) for (fit in MittenFit.entries) for (gauge in listOf("14" to "12", "22" to "24", "34" to "36")) {
            val c = calc(
                Inputs.STITCHES to gauge.first, Inputs.ROWS to gauge.second,
                CrochetMittens.PALM to "${size.palm}", CrochetMittens.HAND to "${size.hand}",
                CrochetMittens.THUMB_BASE to "${size.thumbBase}", CrochetMittens.THUMB_LEN to "${size.thumbLen}",
                CrochetMittens.THUMB_CIRC to "${size.thumbCirc}", CrochetMittens.CUFF to "${size.cuff}",
                CrochetMittens.FIT to fit.name,
            )
            check(c)
        }
    }

    @Test
    fun `крайние размеры`() {
        check(
            calc(
                CrochetMittens.PALM to "10", CrochetMittens.HAND to "12", CrochetMittens.THUMB_BASE to "3",
                CrochetMittens.THUMB_LEN to "3", CrochetMittens.THUMB_CIRC to "3.5", CrochetMittens.CUFF to "1",
            ),
        )
        check(
            calc(
                CrochetMittens.PALM to "30", CrochetMittens.HAND to "26", CrochetMittens.THUMB_BASE to "8",
                CrochetMittens.THUMB_LEN to "10", CrochetMittens.THUMB_CIRC to "10", CrochetMittens.CUFF to "20",
            ),
        )
    }

    @Test
    fun `короткая ладонь — ошибка сочетания`() {
        val r = CrochetMittens.calculate(CrochetMittens.example + (CrochetMittens.HAND to "8") + (CrochetMittens.THUMB_BASE to "12"))
        assertTrue(r is Calc.Invalid && GENERAL_ERROR in r.errors, "$r")
    }

    @Test
    fun `толстый палец на узкой ладони — ошибка сочетания`() {
        val r = CrochetMittens.calculate(CrochetMittens.example + (CrochetMittens.PALM to "10") + (CrochetMittens.THUMB_CIRC to "10"))
        assertTrue(r is Calc.Invalid && GENERAL_ERROR in r.errors, "$r")
    }

    @Test
    fun `ошибки ввода привязаны к полям`() {
        val r = CrochetMittens.calculate(CrochetMittens.example + (CrochetMittens.PALM to "99") + (CrochetMittens.CUFF to ""))
        assertTrue(r is Calc.Invalid && CrochetMittens.PALM in r.errors && CrochetMittens.CUFF in r.errors)
    }

    @Test
    fun `зеркальная варежка считается как вручную`() {
        // n = 48, h = 5, сдвиг 2: у второй варежки 48/2 − 2 − 5 = 17 сбн до цепочки; вместе 2 + 17 = 19 = 24 − 5
        val p = calc().plan
        assertEquals(17, p.mirrorShift)
        assertEquals(24 - 5, p.holeShift + p.mirrorShift)
    }

    @Test
    fun `слишком мелкая мерка при толстой пряже — предупреждение`() {
        // 5 п/10 см = 0,5 п/см; ладонь 10 см × 1,05 × 0,5 = 5 петель, а минимум 16
        val c = calc(
            Inputs.STITCHES to "5", Inputs.ROWS to "6", CrochetMittens.PALM to "10", CrochetMittens.HAND to "14",
            CrochetMittens.THUMB_BASE to "3", CrochetMittens.THUMB_LEN to "4", CrochetMittens.THUMB_CIRC to "4",
            CrochetMittens.CUFF to "2",
        )
        assertEquals(16, c.plan.stitches)
        assertTrue(CrochetMittens.result(c).notes.any { "тонкую пряжу" in it })
        assertTrue(CrochetMittens.result(calc()).notes.none { "тонкую пряжу" in it })
    }
}
