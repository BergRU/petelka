// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.yarn.Yarn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YarnTest {
    private val base = mapOf(
        Yarn.SAMPLE_WEIGHT to "12", Yarn.SAMPLE_W to "15", Yarn.SAMPLE_H to "20",
        Yarn.AREA to "3000", Yarn.SKEIN_WEIGHT to "50", Yarn.SKEIN_LENGTH to "130", Yarn.RESERVE to "10",
    )

    private fun ok(m: Map<String, String>) = (Yarn.estimate(m) as Calc.Ok).value

    @Test
    fun `расход как на бумаге`() {
        // 12 г на 300 см2 = 0,04 г/см2; 3000 см2 -> 120 г; +10% -> 132 г; 132/50 -> 3 мотка; 132*130/50 = 343,2 -> 344 м
        val e = ok(base)
        assertEquals(0.04, e.gramsPerCm2, 1e-9)
        assertEquals(132, e.grams)
        assertEquals(3, e.skeins)
        assertEquals(344, e.meters)
    }

    @Test
    fun `без метража мотка метров нет`() {
        assertNull(ok(base - Yarn.SKEIN_LENGTH).meters)
    }

    @Test
    fun `ровно в моток не добавляет лишний`() {
        val e = ok(base + (Yarn.AREA to "2500") + (Yarn.RESERVE to "0"))
        assertEquals(100, e.grams)
        assertEquals(2, e.skeins)
    }

    @Test
    fun `площадь из ширины и длины`() {
        val e = ok(base - Yarn.AREA + (Yarn.WIDTH to "50") + (Yarn.LENGTH to "60"))
        assertEquals(3000.0, e.areaCm2, 1e-9)
        assertEquals(132, e.grams)
    }

    @Test
    fun `ошибки у полей`() {
        val r = Yarn.estimate(mapOf(Yarn.SAMPLE_WEIGHT to "abc", Yarn.SKEIN_LENGTH to "1"))
        val errors = assertIs<Calc.Invalid>(r).errors
        assertTrue(Yarn.SAMPLE_WEIGHT in errors)
        assertTrue(Yarn.SAMPLE_W in errors)
        assertTrue(Yarn.AREA in errors)
        assertTrue(Yarn.SKEIN_LENGTH in errors)
        assertTrue(errors.values.all { it.isNotBlank() })
        val w = assertIs<Calc.Invalid>(Yarn.estimate(base - Yarn.AREA + (Yarn.WIDTH to "50"))).errors
        assertTrue(Yarn.LENGTH in w)
    }

    private val subst = mapOf(
        Yarn.ORIG_GRAMS to "400", Yarn.ORIG_METERS to "200", Yarn.ORIG_METERS_WEIGHT to "100",
        Yarn.NEW_METERS to "250", Yarn.NEW_METERS_WEIGHT to "100", Yarn.NEW_SKEIN_WEIGHT to "50",
    )

    @Test
    fun `замена пряжи по метражу`() {
        // нужно 800 м; новая 2,5 м/г -> 320 г -> 7 мотков по 50; отличие 25% -> предупреждение
        val s = (Yarn.substitute(subst) as Calc.Ok).value
        assertEquals(800, s.neededMeters)
        assertEquals(320, s.grams)
        assertEquals(7, s.skeins)
        assertTrue(s.thicknessDiffers)
    }

    @Test
    fun `похожая толщина без предупреждения`() {
        val s = (Yarn.substitute(subst + (Yarn.NEW_METERS to "220")) as Calc.Ok).value
        assertFalse(s.thicknessDiffers)
        assertEquals(364, s.grams) // 800/2,2 = 363,6
    }

    @Test
    fun `ошибки замены`() {
        val e = assertIs<Calc.Invalid>(Yarn.substitute(subst - Yarn.NEW_METERS)).errors
        assertNotNull(e[Yarn.NEW_METERS])
    }
}
