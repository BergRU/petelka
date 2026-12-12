// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Общие правила для всех изделий. Новое изделие проходит эти проверки автоматически,
 * как только оно попало в [Patterns.all] с ready = true.
 */
class PatternsContractTest {
    private val ready = Patterns.all.filter { it.ready }

    @Test
    fun `id изделий и терминов не повторяются`() {
        val ids = Patterns.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "повтор id изделия: ${ids.groupBy { it }.filter { it.value.size > 1 }.keys}")
        val keys = Glossary.allTerms.map { it.key }
        assertEquals(keys.size, keys.toSet().size, "повтор ключа словаря: ${keys.groupBy { it }.filter { it.value.size > 1 }.keys}")
    }

    @Test
    fun `поля описаны правильно`() {
        for (p in ready) {
            val ids = p.inputs.map { it.id }
            assertEquals(ids.size, ids.toSet().size, "${p.id}: повтор id поля")
            assertTrue(GENERAL_ERROR !in ids, "${p.id}: пустой id поля")
            p.inputs.flatMap { it.terms }.forEach { assertTrue(Glossary[it] != null, "${p.id}: нет термина $it") }
            p.presets.forEach { preset ->
                preset.values.keys.forEach { assertTrue(it in ids, "${p.id}: пресет «${preset.title}» заполняет неизвестное поле $it") }
            }
            p.inputs.filterIsInstance<NumberInput>().forEach {
                assertTrue(it.missing.isNotBlank() && it.outOfRange.isNotBlank(), "${p.id}.${it.id}: нет текстов ошибок")
            }
        }
    }

    @Test
    fun `пример каждого изделия считается и результат цельный`() {
        for (p in ready) {
            assertTrue(p.example.isNotEmpty(), "${p.id}: нет примера")
            val shown = p.defaults() + p.example
            p.inputs.filterIsInstance<NumberInput>().filter { it.isVisible(shown, p.inputs) }.forEach {
                assertTrue(it.id in p.example, "${p.id}: в примере нет поля ${it.id}")
            }
            p.inputs.mapNotNull { it.showIf }.forEach { c ->
                val choice = p.inputs.firstOrNull { it.id == c.choiceId } as? ChoiceInput
                assertTrue(choice != null, "${p.id}: showIf ссылается на неизвестный выбор ${c.choiceId}")
                c.values.forEach { v -> assertTrue(choice!!.options.any { it.id == v }, "${p.id}: showIf — нет варианта $v") }
            }
            val r = when (val c = p.calculate(p.example)) {
                is Calc.Ok -> c.value
                is Calc.Invalid -> fail("${p.id}: пример не посчитался: ${c.errors}")
            }
            assertResultSane(p.id, r)
        }
    }

    @Test
    fun `каждый пресет с примером плотности считается`() {
        for (p in ready) for (preset in p.presets) {
            val values = p.defaults() + p.example + preset.values
            when (val c = p.calculate(values)) {
                is Calc.Ok -> assertResultSane("${p.id} / ${preset.title}", c.value)
                is Calc.Invalid -> fail("${p.id}: пресет «${preset.title}» не посчитался: ${c.errors}")
            }
        }
    }

    @Test
    fun `пустая форма даёт ошибки по полям, а не падение`() {
        for (p in ready) {
            val c = p.calculate(p.defaults())
            if (p.inputs.any { it is NumberInput }) {
                assertTrue(c is Calc.Invalid, "${p.id}: пустая форма посчиталась")
                c.errors.keys.forEach { key -> assertTrue(key == GENERAL_ERROR || p.inputs.any { it.id == key }, "${p.id}: ошибка по неизвестному полю $key") }
            }
        }
    }

    private fun assertResultSane(name: String, r: PatternResult) {
        assertTrue(r.headline.isNotBlank(), "$name: пустой заголовок")
        assertTrue(r.steps.isNotEmpty(), "$name: нет шагов")
        r.steps.forEach { s ->
            assertTrue(s.title.isNotBlank() && s.text.isNotBlank(), "$name: пустой шаг")
            s.terms.forEach { assertTrue(Glossary[it] != null, "$name: шаг «${s.title}» ссылается на неизвестный термин $it") }
            assertTrue("null" !in s.text && "NaN" !in s.text && "Infinity" !in s.text, "$name: мусор в тексте «${s.text}»")
        }
        r.tables.forEach { t ->
            t.rows.forEach { row -> assertEquals(t.columns.size, row.cells.size, "$name: таблица «${t.title}» — число ячеек") }
            val nums = t.rows.mapNotNull { it.row }
            assertTrue(nums.zipWithNext().all { (a, b) -> b > a }, "$name: таблица «${t.title}» — ряды не по возрастанию")
        }
        r.schematics.forEach { s ->
            assertTrue(s.regions.isNotEmpty(), "$name: выкройка «${s.title}» пустая")
            s.regions.forEach { reg ->
                assertTrue(reg.outline.size >= 3, "$name: в выкройке «${s.title}» область меньше трёх точек")
                assertTrue(reg.outline.all { it.x.isFinite() && it.y.isFinite() && it.x >= -0.01 && it.y >= -0.01 }, "$name: точки выкройки вне листа")
            }
        }
        r.fabricAreaCm2?.let { assertTrue(it > 0 && it.isFinite(), "$name: площадь полотна $it") }
    }
}
