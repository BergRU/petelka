// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.chart

import io.github.bergru.petelka.engine.Glossary
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChartTest {
    private fun knit(w: Int, h: Int, mode: Mode = Mode.ROUND) = Chart.blank(Technique.KNIT, mode, w, h)

    @Test
    fun `каталог знаков целый`() {
        assertEquals(ChartSymbols.all.size, ChartSymbols.all.map { it.id }.toSet().size)
        for (s in ChartSymbols.all) {
            assertTrue(s.title.isNotBlank() && s.explain.isNotBlank(), s.id)
            assertTrue(s.id != ChartSymbols.CONT && !s.id.any { it in "|,.*" }, s.id)
            s.termKey?.let { assertNotNull(Glossary[it], "нет термина $it") }
            for (sh in s.shapes) when (sh) {
                is Shape.Line -> assertTrue(listOf(sh.x1, sh.x2).all { it in 0f..s.width.toFloat() } && listOf(sh.y1, sh.y2).all { it in 0f..1f }, s.id)
                is Shape.Circle -> assertTrue(sh.cx in 0f..s.width.toFloat() && sh.cy in 0f..1f, s.id)
                is Shape.Box -> assertTrue(sh.x + sh.w <= s.width && sh.y + sh.h <= 1f, s.id)
            }
        }
        assertEquals(10, ChartSymbols.knit.size)
        assertEquals(10, ChartSymbols.crochet.size)
        assertTrue(CHART_TERMS.map { it.key }.all { Glossary[it] != null })
    }

    @Test
    fun `коса занимает четыре клетки и не помещается у края`() {
        val c = knit(6, 1)
        val a = c.place(1, 0, "cr")
        assertEquals("cr", a.cell(1, 0).symbol)
        assertEquals(listOf("~", "~", "~"), (2..4).map { a.cell(it, 0).symbol })
        assertEquals(1, a.cableStart(3, 0))
        assertEquals(1, a.cableStart(1, 0))
        assertNull(a.cableStart(0, 0))
        assertSame(c, c.place(3, 0, "cr"))
        assertTrue(a.validate().isEmpty())
    }

    @Test
    fun `перезапись куска косы стирает всю косу`() {
        val a = knit(8, 1).place(2, 0, "cl")
        val b = a.place(4, 0, "p")
        assertEquals(listOf("k", "k", "k", "k", "p", "k", "k", "k"), (0..7).map { b.cell(it, 0).symbol })
        val c = a.place(0, 0, "cr")
        assertEquals("cr", c.cell(0, 0).symbol)
        assertEquals("k", c.cell(4, 0).symbol)
        assertTrue(c.validate().isEmpty())
    }

    @Test
    fun `краска косы целиком`() {
        val c = Chart.blank(Technique.KNIT, Mode.ROUND, 5, 1, listOf(1, 2)).place(0, 0, "cr").paint(2, 0, 1)
        assertEquals(listOf(1, 1, 1, 1, 0), (0..4).map { c.cell(it, 0).color })
    }

    @Test
    fun `знак чужой техники не ставится`() {
        val c = knit(3, 1)
        assertSame(c, c.place(0, 0, "dc"))
        assertEquals("x", c.place(0, 0, "x").cell(0, 0).symbol)
    }

    @Test
    fun `размер меняется от правого нижнего угла`() {
        val c = knit(3, 2).place(2, 0, "p")
        val w = c.resized(5, 3)
        assertEquals("p", w.cell(4, 0).symbol)
        assertEquals("k", w.cell(2, 0).symbol)
        val n = c.resized(2, 1)
        assertEquals("p", n.cell(1, 0).symbol)
        assertEquals(2 * 1, n.cells.size)
        // коса, обрезанная по краю, не оставляет обломков
        val cable = knit(6, 1).place(0, 0, "cr").resized(5, 1)
        assertTrue(cable.validate().isEmpty())
        assertEquals("k", cable.cell(0, 0).symbol)
    }

    @Test
    fun `смена техники`() {
        val c = knit(3, 1).place(0, 0, "yo").withTechnique(Technique.CROCHET)
        assertEquals(listOf("sc", "sc", "sc"), (0..2).map { c.cell(it, 0).symbol })
        assertTrue(c.validate().isEmpty())
    }

    @Test
    fun `проверка находит обломок косы и неверный баланс`() {
        val broken = Chart(Technique.KNIT, Mode.ROUND, 4, 1, listOf(0), List(4) { Cell("k") }.toMutableList().also { it[2] = Cell("cr") })
        val issues = broken.validate()
        assertEquals(1, issues.size)
        assertTrue(issues[0].isError)
        assertEquals(1, issues[0].row)
        assertEquals(2, issues[0].column) // третья клетка слева в ширине 4 — петля 2 справа

        // накид без убавки: ряд 1 даёт 4, ряд 2 берёт 3
        val c = knit(4, 2).place(0, 0, "yo").place(0, 1, "x")
        val w = c.validate().filter { !it.isError }
        assertEquals(1, w.size)
        assertEquals(2, w[0].row)
        // накид + убавка в одном ряду сходятся
        val ok = knit(4, 2).place(0, 0, "yo").place(1, 0, "k2")
        assertTrue(ok.validate().none { it.isError })
    }

    @Test
    fun `направление рядов`() {
        val f = knit(3, 4, Mode.FLAT)
        assertTrue(f.readsRightToLeft(0) && !f.readsRightToLeft(1) && f.readsRightToLeft(2) && !f.readsRightToLeft(3))
        assertTrue(!f.isWrongSide(0) && f.isWrongSide(1))
        val r = knit(3, 4)
        assertTrue((0..3).all { r.readsRightToLeft(it) && !r.isWrongSide(it) })
    }

    // --- Описание словами ---

    /** Ряд задаётся строкой слева направо, как на экране: k, p, o (накид). */
    private fun row(chart: Chart, y: Int, s: String): Chart {
        var c = chart
        s.forEachIndexed { x, ch -> c = c.place(x, y, if (ch == 'o') "yo" else ch.toString()) }
        return c
    }

    @Test
    fun `по кругу читаем справа налево и сжимаем одинаковые`() {
        // слева направо: p p k k k o  →  справа налево: накид, 3 лиц., 2 изн.
        val c = row(knit(6, 1), 0, "ppkkko")
        assertEquals("накид, 3 лиц., 2 изн.", ChartText.describeRow(c, 0).text)
        assertEquals("Ряд 1 (справа налево)", ChartText.describeRow(c, 0).title)
    }

    @Test
    fun `изнаночный ряд читается слева направо и с изнанки`() {
        val c = row(row(knit(6, 2, Mode.FLAT), 0, "ppkkko"), 1, "ppkkko")
        val r2 = ChartText.describeRow(c, 1)
        // слева направо: p p k k k yo → с изнанки: 2 лиц., 3 изн., накид
        assertEquals("2 лиц., 3 изн., накид.", r2.text)
        assertEquals("Ряд 2 (изнаночный, слева направо)", r2.title)
        assertEquals("накид, 3 лиц., 2 изн.", ChartText.describeRow(c, 0).text)
    }

    @Test
    fun `коса считается одним знаком`() {
        val c = knit(6, 1).place(1, 0, "cr")
        assertEquals("лиц., коса 2×2 вправо (2 петли на доп. спицу за работой), лиц.", ChartText.describeRow(c, 0).text)
        val two = knit(8, 1).place(0, 0, "cl").place(4, 0, "cl")
        assertEquals("коса 2×2 влево (2 петли на доп. спицу перед работой) ×2.", ChartText.describeRow(two, 0).text)
    }

    @Test
    fun `жаккард словами`() {
        // слева направо: Б Б А А А → справа налево: 3 петли цветом А, 2 — цветом Б
        var c = Chart.blank(Technique.KNIT, Mode.ROUND, 5, 1, listOf(0, 1))
        c = c.paint(0, 0, 1).paint(1, 0, 1)
        assertTrue(c.isJacquard)
        assertEquals("3 петли цветом А, 2 петли цветом Б.", ChartText.describeRow(c, 0).text)
        val mixed = c.place(4, 0, "p")
        assertEquals("(изн., 2 лиц.) цветом А, 2 петли цветом Б.", ChartText.describeRow(mixed, 0).text)
    }

    @Test
    fun `раппорт по ширине изделия`() {
        val c = row(knit(4, 1), 0, "pkkk") // справа налево: 3 лиц., изн.
        assertEquals("Повторить 5 раз: 3 лиц., изн.", ChartText.describeRow(c, 0, 20).text)
        assertEquals(RepeatInfo(5, 2), ChartText.repeatInfo(4, 22))
        assertEquals("Повторить 5 раз: 3 лиц., изн. Затем ещё 2 петли: 2 лиц.", ChartText.describeRow(c, 0, 22).text)
        assertEquals(1, ChartText.repeatNotes(c, 22).size)
        assertTrue(ChartText.repeatNotes(c, 22)[0].contains("делиться"))
        assertTrue(ChartText.repeatNotes(c, 20).isEmpty())
        assertTrue(ChartText.repeatNotes(c, 3)[0].contains("шире"))
        assertEquals("3 лиц., изн.", ChartText.describeRow(c, 0, 4).text)
    }

    @Test
    fun `остаток раппорта на изнаночном ряду идёт первым и берётся с правого края схемы`() {
        // ширина схемы 4, изделие 10 петель: 2 повтора и остаток 2
        // слева направо в ряду 1: p k k k; в ряду 2 то же
        val c = row(row(knit(4, 2, Mode.FLAT), 0, "pkkk"), 1, "pkkk")
        assertEquals(
            "Повторить 2 раза: 3 лиц., изн. Затем ещё 2 петли: 2 лиц.",
            ChartText.describeRow(c, 0, 10).text,
        )
        // изнаночный ряд: слева направо; остаток — две правые клетки схемы (k k → читаются как 2 изн.)
        assertEquals(
            "Сначала 2 петли: 2 изн. Затем повторить 2 раза: лиц., 3 изн.",
            ChartText.describeRow(c, 1, 10).text,
        )
    }

    @Test
    fun `остаток не разрывает косу`() {
        val c = knit(4, 1).place(0, 0, "cr")
        // остаток 2 меньше косы — в остаток ничего не попадает
        assertEquals("Повторить 2 раза: коса 2×2 вправо (2 петли на доп. спицу за работой).", ChartText.describeRow(c, 0, 10).text)
    }

    @Test
    fun `коса вправо и влево различаются рисунком и текстом`() {
        val r = ChartSymbols["cr"]!!
        val l = ChartSymbols["cl"]!!
        assertTrue(r.explain.contains("за работой") && l.explain.contains("перед работой"))
        // верхняя (сплошная) линия: у косы вправо снизу-слева вверх-вправо, у косы влево наоборот
        val rTop = r.shapes.first() as Shape.Line
        val lTop = l.shapes.first() as Shape.Line
        assertTrue(rTop.y1 > rTop.y2 && lTop.y1 < lTop.y2)
        // на изнаночной стороне вспомогательная спица держится с противоположной стороны
        assertTrue(r.ws.one.contains("перед работой") && l.ws.one.contains("за работой"))
    }

    @Test
    fun `удаление цвета сдвигает остальные и не перекрашивает чужое`() {
        var c = Chart.blank(Technique.KNIT, Mode.ROUND, 4, 1, listOf(10, 20, 30, 40))
        c = c.paint(1, 0, 1).paint(2, 0, 2).paint(3, 0, 3)
        val r = c.withoutColor(1)
        assertEquals(listOf(10, 30, 40), r.palette)
        assertEquals(listOf(0, 0, 1, 2), (0..3).map { r.cell(it, 0).color })
        // удаление первого: его клетки уходят в новый первый цвет
        val r0 = c.withoutColor(0)
        assertEquals(listOf(20, 30, 40), r0.palette)
        assertEquals(listOf(0, 0, 1, 2), (0..3).map { r0.cell(it, 0).color })
    }

    @Test
    fun `клетки нет петли и продолжения кос не делают схему жаккардом`() {
        var c = Chart.blank(Technique.KNIT, Mode.ROUND, 6, 1, listOf(1, 2)).place(0, 0, "cr").place(5, 0, "x")
        c = c.copy(cells = c.cells.mapIndexed { i, cell -> if (i == 5) cell.copy(color = 1) else cell })
        assertTrue(!c.isJacquard)
    }

    @Test
    fun `описание схемы целиком`() {
        val d = ChartText.describe(knit(4, 3, Mode.FLAT), 8)
        assertEquals(3, d.rows.size)
        assertTrue(d.intro.contains("Ряд 1"))
        assertEquals(listOf(1, 2, 3), d.rows.map { it.row })
        // крючок: в изнаночных рядах без переворота знаков
        val cr = Chart.blank(Technique.CROCHET, Mode.FLAT, 3, 2).place(0, 1, "dc")
        assertEquals("ссн, 2 сбн.", ChartText.describeRow(cr, 1).text)
    }

    // --- Сохранение ---

    @Test
    fun `туда и обратно`() {
        var c = Chart.blank(Technique.KNIT, Mode.FLAT, 9, 5, listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF123456.toInt()))
        c = c.place(0, 0, "cr").place(5, 1, "p", 2).place(8, 4, "yo", 1).paint(7, 2, 2).place(4, 0, "x")
        val text = ChartCodec.encode(c)
        assertEquals(c, ChartCodec.decode(text))
        val crochet = Chart.blank(Technique.CROCHET, Mode.ROUND, 4, 4).place(1, 1, "pi")
        assertEquals(crochet, ChartCodec.decode(ChartCodec.encode(crochet)))
        assertEquals("PCH1|K|R|2|1|FFF3E9DC|k*2", ChartCodec.encode(Chart.blank(Technique.KNIT, Mode.ROUND, 2, 1)))
    }

    @Test
    fun `случайные схемы переживают сохранение`() {
        val rnd = Random(7)
        repeat(50) {
            var c = Chart.blank(Technique.KNIT, Mode.entries.random(rnd), rnd.nextInt(1, 20), rnd.nextInt(1, 20), listOf(1, 2, 3))
            repeat(60) {
                c = c.place(rnd.nextInt(c.width), rnd.nextInt(c.height), ChartSymbols.knit.random(rnd).id, rnd.nextInt(3))
            }
            assertEquals(c, ChartCodec.decode(ChartCodec.encode(c)))
            assertTrue(c.validate().none { it.isError })
        }
    }

    @Test
    fun `битая строка не роняет`() {
        val good = ChartCodec.encode(Chart.blank(Technique.KNIT, Mode.ROUND, 3, 2))
        val bad = listOf(
            "", "мусор", "PCH1", "PCH1|K|R|3|2|FFFFFFFF|k*5", "PCH1|K|R|3|2|FFFFFFFF|k*7", "PCH1|X|R|3|2|FFFFFFFF|k*6",
            "PCH1|K|R|0|2|FFFFFFFF|k*6", "PCH1|K|R|3|2|FFFFFFFF|zz*6", "PCH1|K|R|3|2|FFFFFFFF|k.5*6", "PCH1|K|R|3|2|nothex|k*6",
            "PCH1|K|R|999|2|FFFFFFFF|k*6", "PCH1|K|R|3|2|FFFFFFFF|k*-1,k*7", "PCH1|K|R|3|2|FFFFFFFF|k*99999999999",
            good.substring(0, good.length - 2), "x".repeat(500_000),
        )
        for (b in bad) assertNull(ChartCodec.decode(b), b.take(40))
        // случайный мусор
        val rnd = Random(3)
        repeat(300) {
            val chars = good.toCharArray()
            repeat(3) { chars[rnd.nextInt(chars.size)] = "|,.*~kpx9F-".random(rnd) }
            ChartCodec.decode(String(chars)) // не должно бросать исключение
        }
    }

    @Test
    fun `обломок косы в сохранении чинится`() {
        val c = ChartCodec.decode("PCH1|K|R|3|1|FFFFFFFF|~,k,cr")
        assertNotNull(c)
        assertTrue(c.validate().isEmpty())
    }
}
