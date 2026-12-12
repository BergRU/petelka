// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.yarn.Yarn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class YarnTest {
    private fun ok(c: Calc<Yarn.Usage>): Yarn.Usage = (c as? Calc.Ok)?.value ?: fail("ждали результат: $c")
    private fun okR(c: Calc<Yarn.Replacement>): Yarn.Replacement = (c as? Calc.Ok)?.value ?: fail("ждали результат: $c")
    private fun errs(c: Calc<*>): Map<String, String> = (c as? Calc.Invalid)?.errors ?: fail("ждали ошибки: $c")

    private val base = mapOf(
        "sample_g" to "4", "sample_w" to "10", "sample_h" to "10",
        "area_w" to "50", "area_h" to "60", "skein_g" to "50",
    )

    @Test
    fun `как на бумаге`() {
        // 4 г / 100 см² = 0,04 г/см²; 50×60 = 3000 см² → 120 г; +10 % → 132 г; 132/50 = 2,64 → 3 мотка
        val u = ok(Yarn.usage(base + ("skein_m" to "150")))
        assertEquals(0.04, u.gramsPerCm2, 1e-12)
        assertEquals(3000.0, u.areaCm2, 1e-9)
        assertEquals(120.0, u.baseGrams, 1e-9)
        assertEquals(132.0, u.grams, 1e-9)
        assertEquals(3, u.skeins)
        // 150 м на 50 г → 3 м/г → 396 м
        assertEquals(396.0, u.meters!!, 1e-9)
    }

    @Test
    fun `площадь целиком и запас`() {
        val u = ok(Yarn.usage(base - "area_w" - "area_h" + mapOf("area" to "3000,0", "reserve" to "0")))
        assertEquals(120.0, u.grams, 1e-9)
        assertEquals(3, u.skeins)
        assertNull(u.meters)
    }

    @Test
    fun `целое число мотков без лишнего`() {
        // 100 г ровно на два мотка по 50
        val u = ok(Yarn.usage(base + mapOf("area" to "2500", "reserve" to "0")))
        assertEquals(100.0, u.grams, 1e-9)
        assertEquals(2, u.skeins)
    }

    @Test
    fun `площадь целиком главнее ширины и длины`() {
        val u = ok(Yarn.usage(base + ("area" to "1000")))
        assertEquals(1000.0, u.areaCm2, 1e-9)
    }

    @Test
    fun `ошибки расхода по полям`() {
        val e = errs(Yarn.usage(emptyMap()))
        assertTrue(listOf("sample_g", "sample_w", "sample_h", "area_w", "skein_g").all { it in e })
        assertFalse("area_h" in e)
        assertFalse("reserve" in e)
        assertTrue(e.values.none { it.isBlank() })

        assertTrue("sample_g" in errs(Yarn.usage(base + ("sample_g" to "abc"))))
        assertTrue("sample_w" in errs(Yarn.usage(base + ("sample_w" to "0"))))
        assertTrue("reserve" in errs(Yarn.usage(base + ("reserve" to "150"))))
        assertTrue("skein_m" in errs(Yarn.usage(base + ("skein_m" to "-3"))))
        assertTrue("area" in errs(Yarn.usage(base + ("area" to "0"))))
        // ширина есть, длины нет
        assertTrue("area_h" in errs(Yarn.usage(base - "area_h")))
    }

    @Test
    fun `крайние значения`() {
        val big = ok(Yarn.usage(base + mapOf("area" to "1000000", "sample_g" to "500", "sample_w" to "100", "sample_h" to "100")))
        assertEquals(1_000_000 * 0.05 * 1.1, big.grams, 1e-6)
        val tiny = ok(Yarn.usage(base + mapOf("area" to "1", "reserve" to "0")))
        assertEquals(1, tiny.skeins)
        assertTrue(tiny.notes.isNotEmpty())
    }

    @Test
    fun `предупреждение про лёгкий образец`() {
        val u = ok(Yarn.usage(base + ("sample_g" to "0,2")))
        assertTrue(u.notes.any { "лёгкий" in it })
        assertTrue(u.notes.any { "необычно" in it })
    }

    @Test
    fun `замена пряжи как на бумаге`() {
        // 500 г по 200 м/100 г = 1000 м; новая 250 м/100 г → 400 г; по 50 г → 8 мотков
        val r = okR(Yarn.replace(mapOf("orig_m100" to "200", "new_m100" to "250", "need_g" to "500", "new_skein_g" to "50")))
        assertEquals(1000.0, r.neededMeters, 1e-9)
        assertEquals(400.0, r.newGrams, 1e-9)
        assertEquals(8, r.newSkeins)
        assertEquals(1.25, r.ratio, 1e-12)
        assertTrue(r.differsTooMuch)
        assertTrue(r.notes.any { "образец" in it })
    }

    @Test
    fun `замена в мотках и близкая толщина`() {
        // 5 мотков по 100 г = 500 г; метраж 210 против 200 (5 %) → 500·200/210 ≈ 476,19 г
        val r = okR(Yarn.replace(mapOf("orig_m100" to "200", "new_m100" to "210", "need_skeins" to "5", "orig_skein_g" to "100")))
        assertEquals(500.0 * 200 / 210, r.newGrams, 1e-9)
        assertNull(r.newSkeins)
        assertFalse(r.differsTooMuch)
    }

    @Test
    fun `граница двадцати процентов`() {
        val r = okR(Yarn.replace(mapOf("orig_m100" to "100", "new_m100" to "120", "need_g" to "100")))
        assertFalse(r.differsTooMuch)
        val r2 = okR(Yarn.replace(mapOf("orig_m100" to "100", "new_m100" to "80.5", "need_g" to "100")))
        assertFalse(r2.differsTooMuch)
        val r3 = okR(Yarn.replace(mapOf("orig_m100" to "100", "new_m100" to "79", "need_g" to "100")))
        assertTrue(r3.differsTooMuch)
        assertTrue(r3.notes.first().contains("толще"))
        assertNotNull(r3.notes)
    }

    @Test
    fun `ошибки замены по полям`() {
        val e = errs(Yarn.replace(emptyMap()))
        assertTrue(listOf("orig_m100", "new_m100", "need_skeins").all { it in e })
        assertFalse("orig_skein_g" in e)
        val e2 = errs(Yarn.replace(mapOf("orig_m100" to "200", "new_m100" to "200", "need_skeins" to "3")))
        assertEquals(setOf("orig_skein_g"), e2.keys)
        assertTrue("new_m100" in errs(Yarn.replace(mapOf("orig_m100" to "200", "new_m100" to "5", "need_g" to "100"))))
        assertTrue("new_skein_g" in errs(Yarn.replace(mapOf("orig_m100" to "200", "new_m100" to "200", "need_g" to "100", "new_skein_g" to "x"))))
    }

    @Test
    fun `термины в словаре`() {
        val keys = Yarn.usageInputs.flatMap { it.terms } + Yarn.replaceInputs.flatMap { it.terms }
        for (k in keys) assertNotNull(Glossary[k], k)
    }

    @Test
    fun `нереальные сочетания`() {
        // 500 г на 2×1 см — это 250 г/см²
        assertTrue("sample_g" in errs(Yarn.usage(base + mapOf("sample_g" to "500", "sample_w" to "2", "sample_h" to "1"))))
        // 5000 м в мотке на 50 г — 100 м/г
        assertTrue("skein_m" in errs(Yarn.usage(base + ("skein_m" to "5000"))))
        // граница метража: 30 и 1500 допустимы, 1501 нет
        assertTrue("new_m100" in errs(Yarn.replace(mapOf("orig_m100" to "200", "new_m100" to "1501", "need_g" to "100"))))
        okR(Yarn.replace(mapOf("orig_m100" to "30", "new_m100" to "1500", "need_g" to "100000", "new_skein_g" to "1")))
    }
}
