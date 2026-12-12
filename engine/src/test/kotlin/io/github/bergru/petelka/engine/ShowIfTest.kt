// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShowIfTest {
    private val shape = ChoiceInput("shape", "Форма", "Форма", listOf(Option("ball", "Шар"), Option("cyl", "Цилиндр")), "ball")
    private val height = NumberInput(
        "h", "Размер", "Высота", "см", 1.0..50.0, "Введите высоту", "От 1 до 50 см",
        showIf = ShowIf("shape", "cyl"),
    )
    private val inputs = listOf(shape, height)

    @Test
    fun `скрытое поле не видно и не проверяется`() {
        assertFalse(height.isVisible(emptyMap(), inputs))          // по умолчанию шар
        assertEquals(emptyMap(), validateInputs(inputs, emptyMap()))
    }

    @Test
    fun `видимое поле проверяется`() {
        val raw = mapOf("shape" to "cyl")
        assertTrue(height.isVisible(raw, inputs))
        assertEquals(setOf("h"), validateInputs(inputs, raw).keys)
    }

    @Test
    fun `неизвестное значение выбора считается вариантом по умолчанию`() {
        assertFalse(height.isVisible(mapOf("shape" to "мусор"), inputs))
    }
}
