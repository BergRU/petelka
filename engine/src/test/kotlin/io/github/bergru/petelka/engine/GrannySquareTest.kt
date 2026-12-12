// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.GrannySquare
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class GrannySquareTest {
    private fun run(vararg kv: Pair<String, String>): Calc<PatternResult> =
        GrannySquare.calculate(GrannySquare.defaults() + GrannySquare.example + mapOf(*kv))

    private fun ok(vararg kv: Pair<String, String>): PatternResult = when (val c = run(*kv)) {
        is Calc.Ok -> c.value
        is Calc.Invalid -> fail("ошибки: ${c.errors}")
    }

    private fun err(vararg kv: Pair<String, String>): Map<String, String> = when (val c = run(*kv)) {
        is Calc.Ok -> fail("ожидалась ошибка")
        is Calc.Invalid -> c.errors
    }

    /**
     * Как на бумаге: образец 2 кругов 5 см -> круг добавляет 2,5 см. Квадрат 15 см = 15 / 2,5 = 6 кругов.
     * Ссн в круге 6 = 12 x 6 = 72; групп на стороне 6-2 = 4. Плед 100x140: 100/15 = 6,67 -> ceil(6,67-0,1) = 7;
     * 140/15 = 9,33 -> ceil(9,23) = 10. Всего 70 квадратов, плед 105x150.
     */
    @Test
    fun `ручной расчёт пледа 100 на 140`() {
        val r = ok()
        assertEquals("Свяжите 70 квадратов по 6 кругов", r.headline)
        assertTrue("105×150" in r.summary, r.summary)
        val t = r.tables.single().rows.last()
        assertEquals(listOf("6", "4", "72", "15"), t.cells)
    }

    @Test
    fun `формулы кругов`() {
        val rounds = GrannySquare.rounds(8, 2.5)
        assertEquals(12, rounds[0].dc)
        for (r in rounds) {
            if (r.round >= 2) assertEquals(24 + 12 * r.sideGroups, r.dc)
            assertEquals(r.round * 2.5, r.sideCm, 1e-9)
        }
        assertEquals(listOf(0, 0, 1, 2), rounds.take(4).map { it.sideGroups })
    }

    @Test
    fun `один квадрат без сетки`() {
        val r = ok("mode" to "square")
        assertEquals("Свяжите 6 кругов", r.headline)
        assertEquals(15.0 * 15.0, r.fabricAreaCm2!!, 1e-6)
        assertEquals(1, r.schematics.single().regions.size)
    }

    @Test
    fun `квадратов хватает на плед для разных размеров`() {
        for (side in listOf(12, 15, 20, 25)) for (w in listOf(60, 100, 137, 200)) for (l in listOf(80, 140, 213)) {
            val r = ok("size" to "$side", "bw" to "$w", "bl" to "$l")
            val n = GrannySquare.roundsFor(side.toDouble(), 5.0)
            val s = n * 2.5
            val cols = GrannySquare.squaresFor(w.toDouble(), s)
            val rows = GrannySquare.squaresFor(l.toDouble(), s)
            assertTrue(cols * s >= w - 0.1 * s - 1e-9, "ширина $w при $s")
            assertTrue((cols - 1) * s < w, "лишних столбцов нет")
            assertTrue(rows * s >= l - 0.1 * s - 1e-9)
            assertEquals(cols * rows, r.schematics.single().regions.size)
        }
    }

    @Test
    fun `крайние значения считаются`() {
        ok("mode" to "square", "size" to "5", "sample" to "20")
        ok("mode" to "square", "size" to "60", "sample" to "3")
        ok("mode" to "square", "size" to "5", "sample" to "3", "colors" to "two")
    }

    @Test
    fun `ошибки ввода`() {
        assertTrue("size" in err("size" to "70"))
        assertTrue("sample" in err("sample" to ""))
        assertTrue("bw" in err("bw" to "5"))
        assertTrue("bl" in err("bl" to ""))
        assertTrue(GENERAL_ERROR in err("size" to "60", "sample" to "10", "bw" to "40", "bl" to "40"), "квадрат больше пледа")
        assertTrue(GENERAL_ERROR in err("size" to "5", "sample" to "3", "bw" to "400", "bl" to "400"), "слишком много квадратов")
    }

    @Test
    fun `цвет и соединение попадают в шаги`() {
        val r = ok("colors" to "each", "join" to "sew")
        assertTrue(r.steps.any { it.title == "Смена цвета" })
        assertTrue(r.steps.any { it.title == "Как соединять" && "иглой" in it.text })
        assertTrue(r.steps.any { it.title == "Обвязка края" })
    }

    @Test
    fun `ширина и длина пледа скрыты в режиме квадрата`() {
        val sq = GrannySquare.defaults() + mapOf("mode" to "square", "size" to "15", "sample" to "5")
        val w = GrannySquare.inputs.first { it.id == "bw" }
        assertTrue(!w.isVisible(sq, GrannySquare.inputs))
        assertTrue(GrannySquare.calculate(sq) is Calc.Ok, "без ширины и длины квадрат считается")
        val bl = sq + ("mode" to "blanket")
        assertTrue(w.isVisible(bl, GrannySquare.inputs))
        assertEquals(setOf("bw", "bl"), (GrannySquare.calculate(bl) as Calc.Invalid).errors.keys)
    }

    @Test
    fun `заметка если сторона квадрата отличается от заданной`() {
        // образец 8 см -> круг 4 см; квадрат 15 см = 3,75 -> 4 круга = 16 см
        val r = ok("mode" to "square", "size" to "15", "sample" to "8")
        assertTrue(r.notes.any { "целыми" in it && "16" in it }, r.notes.toString())
        val exact = ok("mode" to "square", "size" to "15", "sample" to "5")
        assertTrue(exact.notes.none { "целыми" in it })
    }

    @Test
    fun `круг 3 без примера про круг 4 и подъём объяснён`() {
        // образец 10 см -> круг 5 см; квадрат 15 см = 3 круга
        val r = ok("mode" to "square", "size" to "15", "sample" to "10")
        val s = r.steps.first { it.title == "Круг 3" }
        assertTrue("3 в. п. подъёма" in s.text && "сс в 3-ю" in s.text.replace("сс в 3-ю в. п.", "сс в 3-ю"))
        assertTrue(r.steps.none { "круге 4" in it.text })
        assertTrue(r.steps.first { it.title == "Круг 2 — углы" }.text.contains("ссн и в арку из 2 в. п."))
    }
}
