// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.AmiInput
import io.github.bergru.petelka.engine.crochet.AmiPlan
import io.github.bergru.petelka.engine.crochet.AmiShape
import io.github.bergru.petelka.engine.crochet.Amigurumi
import io.github.bergru.petelka.engine.crochet.RoundKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class AmigurumiTest {
    private val g = Gauge(14.0, 16.0)

    private fun ok(input: AmiInput): AmiPlan = when (val r = Amigurumi.plan(input)) {
        is Calc.Ok -> r.value
        is Calc.Invalid -> fail("ожидался расчёт, а пришли ошибки: ${r.errors}")
    }

    private fun errors(input: AmiInput): Map<String, String> = when (val r = Amigurumi.plan(input)) {
        is Calc.Ok -> fail("ожидалась ошибка")
        is Calc.Invalid -> r.errors
    }

    /** Разделить по запятым вне скобок. */
    private fun topLevel(s: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        val cur = StringBuilder()
        for (ch in s) {
            when {
                ch == '(' -> { depth++; cur.append(ch) }
                ch == ')' -> { depth--; cur.append(ch) }
                ch == ',' && depth == 0 -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(ch)
            }
        }
        out += cur.toString().trim()
        return out
    }

    /** (взято петель предыдущего круга, получилось петель) по тексту круга. */
    private fun eval(text: String): Pair<Int, Int> {
        var used = 0
        var made = 0
        for (t in topLevel(text)) {
            if (t.startsWith("(")) {
                val times = t.substringAfterLast("× ").trim().toInt()
                val (u, m) = eval(t.substring(1, t.lastIndexOf(")")))
                used += u * times
                made += m * times
            } else when {
                t == "приб" -> { used += 1; made += 2 }
                t == "убав" -> { used += 2; made += 1 }
                t.endsWith(" сбн по кругу") -> { val n = t.removeSuffix(" сбн по кругу").toInt(); used += n; made += n }
                t.endsWith(" сбн") -> { val n = t.removeSuffix(" сбн").toInt(); used += n; made += n }
                else -> fail("не разобрать «$t»")
            }
        }
        return used to made
    }

    private fun assertConsistent(p: AmiPlan) {
        val r = p.rounds
        assertEquals(1, r.first().number)
        assertEquals(RoundKind.RING, r.first().kind)
        r.forEachIndexed { idx, round ->
            assertEquals(idx + 1, round.number, "номера подряд")
            if (idx == 0) return@forEachIndexed
            val prev = r[idx - 1].stitches
            val (used, made) = eval(round.text)
            assertEquals(prev, used, "круг ${round.number}: разобрано петель предыдущего круга (${round.text})")
            assertEquals(round.stitches, made, "круг ${round.number}: получилось петель (${round.text})")
            val delta = round.stitches - prev
            when (round.kind) {
                RoundKind.INC -> assertEquals(6, delta)
                RoundKind.DEC -> assertEquals(-6, delta)
                RoundKind.STRAIGHT -> assertEquals(0, delta)
                RoundKind.RING -> fail()
            }
        }
        assertTrue(p.stitchAreaCm2 > 0)
        val res = Amigurumi.result(p)
        res.steps.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "термин $it") }
        assertEquals(r.size, res.tables.single().rows.size)
    }

    @Test
    fun `шар 10 см считается как вручную`() {
        // Плотность 14 п. и 16 р. на 10 см: петля 1/1,4 = 0,714 см, ряд 0,625 см.
        // Петель по окружности π·10·1,4 = 44 → 44/6 = 7,3 → 7 шестёрок = 42 петли. Диаметр 42·0,714/π = 9,55 см.
        // Высота ≈ ширине: 9,55·1,6 = 15,3 → 15 кругов. На прибавки и убавки уходит 2·7−1 = 13, значит 2 прямых.
        val p = ok(AmiInput(g, AmiShape.BALL, 10.0, 10.0))
        assertEquals(listOf(6, 12, 18, 24, 30, 36, 42, 42, 42, 36, 30, 24, 18, 12, 6), p.rounds.map { it.stitches })
        assertEquals(2, p.straightRounds)
        // 168 (прибавки) + 84 (прямые) + 126 (убавки) = 378 петель
        assertEquals(378, p.totalStitches)
        assertEquals(378 / 1.4 / 1.6, p.stitchAreaCm2, 1e-9)
        assertEquals(9.55, p.diamCm, 0.01)
        assertConsistent(p)
        // круг 3 — (сбн, приб) × 6, круг 4 — прибавки сдвинуты в начало сегмента
        assertEquals("(1 сбн, приб) × 6", p.rounds[2].text)
        assertEquals("(приб, 2 сбн) × 6", p.rounds[3].text)
    }

    @Test
    fun `шар симметричен и убавки зеркальны`() {
        for (d in listOf(4.0, 6.0, 8.0, 10.0, 15.0, 25.0)) {
            val p = ok(AmiInput(g, AmiShape.BALL, d, d))
            val counts = p.rounds.map { it.stitches }
            assertEquals(counts, counts.reversed(), "диаметр $d")
            assertEquals(6, counts.first())
            assertEquals(6, counts.last())
            assertEquals(6 * p.maxPerSeg, counts.max())
            assertConsistent(p)
        }
    }

    @Test
    fun `прибавки соседних кругов сдвинуты и не стоят друг над другом`() {
        for (shape in listOf(AmiShape.BALL, AmiShape.CYLINDER)) {
            val p = ok(AmiInput(g, shape, 20.0, 12.0))
            val incs = p.rounds.filter { it.kind == RoundKind.INC }
            incs.zipWithNext().forEach { (a, b) ->
                assertEquals(a.number + 1, b.number)
                val len = b.perSeg - 1 // петель предыдущего круга на сегмент
                if (len >= 3) {
                    // прошлая прибавка заняла места at и at+1; новая — не на них
                    val d = Math.floorMod(b.at - a.at, len)
                    assertTrue(d != 0 && d != 1, "круги ${a.number}/${b.number}: прибавки друг над другом (${a.at}, ${b.at}, длина $len)")
                }
            }
            val decs = p.rounds.filter { it.kind == RoundKind.DEC }
            decs.zipWithNext().forEach { (a, b) ->
                if (b.perSeg >= 2) assertTrue(a.at != b.at, "убавки друг над другом")
            }
        }
    }

    @Test
    fun `цилиндр с крышкой и без`() {
        val closed = ok(AmiInput(g, AmiShape.CYLINDER, 6.0, 8.0, lid = true))
        val open = ok(AmiInput(g, AmiShape.CYLINDER, 6.0, 8.0, lid = false))
        assertConsistent(closed)
        assertConsistent(open)
        assertEquals(6, closed.rounds.last().stitches)
        assertEquals(6 * open.maxPerSeg, open.rounds.last().stitches)
        assertEquals(13, closed.straightRounds) // 8 см × 1,6 = 12,8
        assertEquals(open.rounds.size + open.maxPerSeg - 1, closed.rounds.size)
    }

    @Test
    fun `конус растёт равномерно от вершины до основания`() {
        val p = ok(AmiInput(g, AmiShape.CONE, 4.0, 10.0))
        assertConsistent(p)
        assertEquals(16, p.rounds.size) // 10 см × 1,6
        assertEquals(6 * p.maxPerSeg, p.rounds.last().stitches)
        assertTrue(p.rounds.zipWithNext().all { (a, b) -> b.stitches >= a.stitches })
        assertTrue(p.rounds.none { it.kind == RoundKind.DEC })
    }

    @Test
    fun `овал от цепочки`() {
        // ширина 6 см: π·6·1,4/6 = 4,4 → 4 шестёрки = 24 петли, Ø 5,46 см; длина 9 см:
        // прямых петель с каждой стороны (9 − 5,46)/0,714 = 4,96 → 5. Первый круг 2·5+6 = 16.
        val p = ok(AmiInput(g, AmiShape.OVAL, 6.0, 9.0))
        assertEquals(5, p.side)
        assertEquals(16, p.rounds.first().stitches)
        assertEquals(10 + 6 * 4, p.rounds.maxOf { it.stitches })
        assertEquals(16, p.rounds.last().stitches)
        assertConsistent(p)
        assertEquals(9.0, p.lengthCm, 0.4)
        val counts = p.rounds.map { it.stitches }
        assertEquals(counts, counts.reversed())
        assertEquals(2, Amigurumi.result(p).schematics.size)
    }

    @Test
    fun `таблицы и выкройки для всех форм и размеров`() {
        for (shape in AmiShape.entries) for (d in listOf(3.0, 7.0, 12.0, 30.0)) for (hh in listOf(8.0, 15.0, 40.0)) {
            val r = Amigurumi.plan(AmiInput(g, shape, d, hh))
            if (r is Calc.Ok) {
                assertConsistent(r.value)
                Amigurumi.result(r.value).schematics.forEach { sch ->
                    sch.regions.forEach { reg ->
                        assertTrue(reg.outline.all { it.x >= -0.001 && it.y >= -0.001 })
                    }
                }
            }
        }
    }

    @Test
    fun `высота цилиндра входит в выкройку`() {
        val p = ok(AmiInput(g, AmiShape.CYLINDER, 6.0, 8.0))
        val ys = Amigurumi.result(p).schematics.first().regions.first().outline.map { it.y }
        assertEquals(p.heightCm, ys.max(), 1e-9)
        assertEquals(13 / 1.6, p.heightCm, 1e-9)
    }

    @Test
    fun `ошибки ввода привязаны к полям`() {
        assertTrue(Amigurumi.DIAM in errors(AmiInput(g, AmiShape.BALL, 2.0, 2.0)))
        assertTrue(Amigurumi.HEIGHT in errors(AmiInput(g, AmiShape.CONE, 12.0, 3.0)))
        assertTrue(Amigurumi.HEIGHT in errors(AmiInput(g, AmiShape.OVAL, 8.0, 8.0)))
        assertTrue(Amigurumi.HEIGHT in errors(AmiInput(g, AmiShape.CYLINDER, 6.0, 0.1)))
        val e = Amigurumi.calculate(Amigurumi.example + (Amigurumi.DIAM to "abc"))
        assertTrue(e is Calc.Invalid && Amigurumi.DIAM in e.errors)
    }

    @Test
    fun `пример и пресеты считаются через форму`() {
        assertTrue(Amigurumi.calculate(Amigurumi.example) is Calc.Ok)
        for (pr in Amigurumi.presets) {
            val c = Amigurumi.calculate(Amigurumi.defaults() + Amigurumi.example + pr.values)
            assertTrue(c is Calc.Ok, pr.title)
        }
    }

    @Test
    fun `высота и верх скрыты, когда не нужны`() {
        val inputs = Amigurumi.inputs
        val height = inputs.first { it.id == Amigurumi.HEIGHT }
        val lid = inputs.first { it.id == Amigurumi.LID }
        fun raw(shape: AmiShape) = Amigurumi.example + (Amigurumi.SHAPE to shape.name)
        assertTrue(!height.isVisible(raw(AmiShape.BALL), inputs))
        assertTrue(height.isVisible(raw(AmiShape.CONE), inputs))
        assertTrue(height.isVisible(raw(AmiShape.OVAL), inputs))
        assertTrue(lid.isVisible(raw(AmiShape.CYLINDER), inputs))
        assertTrue(!lid.isVisible(raw(AmiShape.CONE), inputs))
        // шар считается без высоты, высота равна диаметру
        val ball = Amigurumi.calculate(raw(AmiShape.BALL))
        assertTrue(ball is Calc.Ok)
        // конус без высоты — ошибка именно по полю высоты
        val cone = Amigurumi.calculate(raw(AmiShape.CONE))
        assertTrue(cone is Calc.Invalid && cone.errors.keys == setOf(Amigurumi.HEIGHT))
        // конус без «верха цилиндра» считается
        assertTrue(Amigurumi.calculate(raw(AmiShape.CONE) + (Amigurumi.HEIGHT to "8")) is Calc.Ok)
    }

    @Test
    fun `конус не ниже полутора m кругов`() {
        // 4 см: m = 3, минимум ceil(4,5) = 5 кругов = 3,1 см при 1,6 кр./см
        assertTrue(Amigurumi.HEIGHT in errors(AmiInput(g, AmiShape.CONE, 4.0, 2.5))) // 4 круга < 5
        assertEquals(5, ok(AmiInput(g, AmiShape.CONE, 4.0, 3.0)).rounds.size) // ровно 5
    }

    @Test
    fun `глазки до набивки, безопасность и подсказки`() {
        for (shape in AmiShape.entries) {
            val titles = Amigurumi.result(ok(AmiInput(g, shape, 6.0, 12.0))).steps.map { it.title }
            val eyes = titles.indexOf("Глазки и носик")
            assertTrue(eyes > 0)
            titles.forEachIndexed { idx, t ->
                if (t.startsWith("Набивка")) assertTrue(eyes < idx, "глазки идут до набивки ($shape)")
            }
        }
        val eyesText = Amigurumi.result(ok(AmiInput(g, AmiShape.BALL, 8.0, 8.0))).steps.first { it.title == "Глазки и носик" }.text
        assertTrue("до 3 лет" in eyesText && "булавки" in eyesText && "без комков" in eyesText)
    }

    @Test
    fun `цилиндр советует заднюю стенку, овал не переворачивают`() {
        val cyl = Amigurumi.result(ok(AmiInput(g, AmiShape.CYLINDER, 6.0, 8.0)))
        val wall = cyl.steps.first { it.title.contains("прямые") }
        assertTrue("back_loop" in wall.terms && "заднюю стенку" in wall.text)
        val oval = Amigurumi.result(ok(AmiInput(g, AmiShape.OVAL, 6.0, 9.0)))
        val start = oval.steps.first { it.title.startsWith("Круг 1") }
        assertTrue("Поверните" !in start.text && "не переворачивайте" in start.text)
    }

    @Test
    fun `при двух шестёрках нет двойного круга в тексте, ссылки на приб и убав в словаре`() {
        val p = ok(AmiInput(g, AmiShape.BALL, 3.0, 3.0))
        assertEquals(2, p.maxPerSeg)
        val step = Amigurumi.result(p).steps.first { it.title.contains("прибавки") }
        assertTrue("в круге 2 — 12 петель" in step.text && "в круге 2 — 12, " !in step.text)
        assertTrue("inc_abbr" in step.terms)
        assertTrue(Glossary["dec_abbr"] != null && Glossary["inc_abbr"] != null)
    }

    @Test
    fun `заметка о длине овала и основание конуса`() {
        // петля 2,5 см: длина 13 см округляется до 12,05 см
        val oval = Amigurumi.result(ok(AmiInput(Gauge(4.0, 5.0), AmiShape.OVAL, 8.0, 13.0)))
        assertTrue(oval.notes.any { it.contains("Длина овала") })
        val cone = Amigurumi.result(ok(AmiInput(g, AmiShape.CONE, 4.0, 10.0)))
        assertTrue(cone.steps.any { it.text.contains("как дно цилиндра") })
    }
}
