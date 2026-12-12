// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

/**
 * Ориентировочные мерки головы по возрасту. Нужны, когда мерку снять не у кого.
 * [depthCm] — глубина шапки от линии бровей до макушки, без отворота.
 * Значения — средние по распространённым размерным таблицам для вязания; живая мерка всегда точнее.
 */
data class HeadSize(val title: String, val headCm: Double, val depthCm: Double, val cuffCm: Double)

val HEAD_SIZES = listOf(
    HeadSize("Новорождённый (0–3 мес)", 38.0, 12.0, 3.0),
    HeadSize("3–6 месяцев", 42.0, 13.0, 3.0),
    HeadSize("6–12 месяцев", 45.0, 14.0, 4.0),
    HeadSize("1–2 года", 47.0, 15.0, 4.0),
    HeadSize("2–3 года", 49.0, 16.0, 4.0),
    HeadSize("3–5 лет", 51.0, 17.0, 5.0),
    HeadSize("6–9 лет", 53.0, 18.0, 5.0),
    HeadSize("10–14 лет", 55.0, 19.0, 5.0),
    HeadSize("Взрослый S (54–55)", 55.0, 20.0, 6.0),
    HeadSize("Взрослый M (56–57)", 57.0, 21.0, 6.0),
    HeadSize("Взрослый L (58–59)", 59.0, 22.0, 6.0),
    HeadSize("Взрослый XL (60–61)", 61.0, 23.0, 6.0),
)
