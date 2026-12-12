// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommonTest {
    @Test
    fun `склонения`() {
        assertEquals("1 петля", stitchesWord(1))
        assertEquals("3 петли", stitchesWord(3))
        assertEquals("12 петель", stitchesWord(12))
        assertEquals("21 петля", stitchesWord(21))
        assertEquals("111 петель", stitchesWord(111))
        assertEquals("62 ряда", rowsWord(62))
        assertEquals("50 рядов", rowsWord(50))
    }

    @Test
    fun `сантиметры`() {
        assertEquals("12,4", fmtCm(12.44))
        assertEquals("10", fmtCm(9.98))
        assertEquals("0,5", fmtCm(0.5))
    }

    @Test
    fun `ввод с запятой и точкой`() {
        assertEquals(22.5, parseNumber("22,5"))
        assertEquals(22.5, parseNumber(" 22.5 "))
        assertNull(parseNumber(""))
        assertNull(parseNumber("abc"))
    }

    @Test
    fun `раскладка по спицам`() {
        assertEquals(listOf(16, 15, 15, 15), splitEvenly(61, 4))
        assertEquals(listOf(2, 2, 2, 2), splitEvenly(8, 4))
    }
}
