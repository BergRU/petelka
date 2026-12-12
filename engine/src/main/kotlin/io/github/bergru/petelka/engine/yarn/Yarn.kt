// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.yarn

import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.parseNumber
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.validateInputs
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Расчёт пряжи. Формулы:
 *  плотность образца  d = вес образца (г) / (ширина × высота образца, см²)    — граммов на см²
 *  граммы             g = d × площадь изделия (см²) × (1 + запас/100)
 *  мотки              n = вверх(g / вес мотка)
 *  метры              m = g × метров в мотке / вес мотка
 * Замена пряжи: нужный метраж M = граммы исходной × (метры/вес исходной); граммы новой = M / (метры/вес новой);
 * если «метров на грамм» у двух пряж различается больше чем на 20% — толщина разная, плотность придётся подбирать заново.
 */
object Yarn {
    const val DEFAULT_RESERVE = 10.0

    /** Насколько (доля) метраж на грамм может отличаться, чтобы пряжу ещё считать «той же толщины». */
    const val THICKNESS_TOLERANCE = 0.20

    // ключи полей расчёта по образцу
    const val SAMPLE_WEIGHT = "sampleWeight"
    const val SAMPLE_W = "sampleW"
    const val SAMPLE_H = "sampleH"
    const val AREA = "area"
    const val WIDTH = "width"
    const val LENGTH = "length"
    const val SKEIN_WEIGHT = "skeinWeight"
    const val SKEIN_LENGTH = "skeinLength"
    const val RESERVE = "reserve"

    // ключи полей замены
    const val ORIG_GRAMS = "origGrams"
    const val ORIG_METERS = "origMeters"
    const val ORIG_METERS_WEIGHT = "origMetersWeight"
    const val NEW_METERS = "newMeters"
    const val NEW_METERS_WEIGHT = "newMetersWeight"
    const val NEW_SKEIN_WEIGHT = "newSkeinWeight"

    private fun num(id: String, label: String, unit: String, range: ClosedFloatingPointRange<Double>, missing: String, out: String) =
        NumberInput(id, "Пряжа", label, unit, range, missing, out)

    private val sampleSpecs = listOf(
        num(SAMPLE_WEIGHT, "Вес образца", "г", 0.5..500.0,
            "Взвесьте образец и впишите вес в граммах.", "Вес образца обычно от 5 до 100 граммов. Проверьте число."),
        num(SAMPLE_W, "Ширина образца", "см", 3.0..60.0,
            "Измерьте ширину образца линейкой.", "Ширина образца обычно от 8 до 30 см. Проверьте число."),
        num(SAMPLE_H, "Высота образца", "см", 3.0..60.0,
            "Измерьте высоту образца линейкой.", "Высота образца обычно от 8 до 30 см. Проверьте число."),
        num(SKEIN_WEIGHT, "Вес одного мотка", "г", 5.0..2000.0,
            "Вес мотка написан на этикетке, например 50 или 100 граммов.", "Вес мотка обычно от 25 до 500 граммов. Проверьте этикетку."),
        num(RESERVE, "Запас", "%", 0.0..50.0,
            "Впишите запас в процентах. Если не уверены, 10.", "Запас обычно от 5 до 20 процентов."),
    )

    class Estimate(
        val gramsPerCm2: Double,
        val areaCm2: Double,
        /** Граммы с запасом, округлённые вверх до целых. */
        val grams: Int,
        val skeins: Int,
        /** Метры с запасом, если известен метраж мотка. */
        val meters: Int?,
        val notes: List<String>,
    )

    /** [raw]: поля образца и мотка; площадь — либо [AREA], либо [WIDTH] и [LENGTH]; [SKEIN_LENGTH] необязательно. */
    fun estimate(raw: Map<String, String>): Calc<Estimate> {
        val errors = validateInputs(sampleSpecs, raw).toMutableMap()
        var area: Double? = null
        val areaText = raw[AREA].orEmpty()
        if (areaText.isNotBlank()) {
            val a = parseNumber(areaText)
            when {
                a == null -> errors[AREA] = "Здесь нужно число, например 2400."
                a !in 10.0..200_000.0 -> errors[AREA] = "Площадь изделия — от 10 до 200 000 см². Проверьте число."
                else -> area = a
            }
        } else if (raw[WIDTH].orEmpty().isBlank() && raw[LENGTH].orEmpty().isBlank()) {
            errors[AREA] = "Впишите площадь изделия или ширину и длину."
        } else {
            val w = parseNumber(raw[WIDTH].orEmpty())
            val l = parseNumber(raw[LENGTH].orEmpty())
            if (w == null) errors[WIDTH] = "Впишите ширину изделия в сантиметрах."
            else if (w !in 1.0..1000.0) errors[WIDTH] = "Ширина — от 1 до 1000 см."
            if (l == null) errors[LENGTH] = "Впишите длину изделия в сантиметрах."
            else if (l !in 1.0..1000.0) errors[LENGTH] = "Длина — от 1 до 1000 см."
            if (w != null && l != null && w in 1.0..1000.0 && l in 1.0..1000.0) area = w * l
        }
        var skeinLength: Double? = null
        val slText = raw[SKEIN_LENGTH].orEmpty()
        if (slText.isNotBlank()) {
            val s = parseNumber(slText)
            when {
                s == null -> errors[SKEIN_LENGTH] = "Здесь нужно число, например 200."
                s !in 5.0..5000.0 -> errors[SKEIN_LENGTH] = "Метров в мотке обычно от 50 до 1000. Проверьте этикетку."
                else -> skeinLength = s
            }
        }
        if (errors.isNotEmpty() || area == null) return Calc.Invalid(errors)

        val sw = parseNumber(raw[SAMPLE_WEIGHT]!!)!!
        val sampleArea = parseNumber(raw[SAMPLE_W]!!)!! * parseNumber(raw[SAMPLE_H]!!)!!
        val skeinWeight = parseNumber(raw[SKEIN_WEIGHT]!!)!!
        val reserve = parseNumber(raw[RESERVE]!!)!!

        val density = sw / sampleArea
        val gramsExact = density * area * (1 + reserve / 100)
        val skeins = ceilSafe(gramsExact / skeinWeight).coerceAtLeast(1)
        val meters = skeinLength?.let { ceilSafe(gramsExact * it / skeinWeight) }
        val notes = buildList {
            if (sampleArea < 100.0) add("Образец маленький: чем больше квадрат (лучше 15×15 см), тем точнее расчёт.")
            if (skeins * skeinWeight - gramsExact < 0.1 * skeinWeight) {
                add("Пряжи почти впритык: на всякий случай купите ещё один моток.")
            }
        }
        return Calc.Ok(Estimate(density, area, ceilSafe(gramsExact), skeins, meters, notes))
    }

    class Substitution(
        val neededMeters: Int,
        val grams: Int,
        val skeins: Int,
        /** true — толщина пряжи заметно отличается. */
        val thicknessDiffers: Boolean,
        val note: String,
    )

    /** Замена пряжи по метражу. Метры на грамм у каждой пряжи = метры / вес, к которому они относятся. */
    fun substitute(raw: Map<String, String>): Calc<Substitution> {
        val specs = listOf(
            num(ORIG_GRAMS, "Сколько граммов нужно по описанию", "г", 1.0..20000.0,
                "Впишите, сколько граммов исходной пряжи требует описание. Если в мотках, умножьте на вес мотка.",
                "Граммов обычно от 20 до 3000. Проверьте число."),
            num(ORIG_METERS, "Метров в исходной пряже", "м", 5.0..5000.0,
                "Метраж исходной пряжи на этикетке, например 200 м.", "Метров обычно от 50 до 1000. Проверьте этикетку."),
            num(ORIG_METERS_WEIGHT, "…на сколько граммов", "г", 5.0..2000.0,
                "Впишите вес, на который указан метраж, например 100.", "Обычно метраж указан на 50 или 100 граммов."),
            num(NEW_METERS, "Метров в новой пряже", "м", 5.0..5000.0,
                "Метраж новой пряжи на этикетке.", "Метров обычно от 50 до 1000. Проверьте этикетку."),
            num(NEW_METERS_WEIGHT, "…на сколько граммов", "г", 5.0..2000.0,
                "Впишите вес, на который указан метраж, например 100.", "Обычно метраж указан на 50 или 100 граммов."),
            num(NEW_SKEIN_WEIGHT, "Вес мотка новой пряжи", "г", 5.0..2000.0,
                "Вес мотка новой пряжи с этикетки.", "Вес мотка обычно от 25 до 500 граммов."),
        )
        val errors = validateInputs(specs, raw)
        if (errors.isNotEmpty()) return Calc.Invalid(errors)
        val v = specs.associate { it.id to parseNumber(raw[it.id]!!)!! }
        val origPerGram = v.getValue(ORIG_METERS) / v.getValue(ORIG_METERS_WEIGHT)
        val newPerGram = v.getValue(NEW_METERS) / v.getValue(NEW_METERS_WEIGHT)
        val meters = v.getValue(ORIG_GRAMS) * origPerGram
        val gramsExact = meters / newPerGram
        val skeins = ceilSafe(gramsExact / v.getValue(NEW_SKEIN_WEIGHT)).coerceAtLeast(1)
        val diff = abs(newPerGram / origPerGram - 1)
        val differs = diff > THICKNESS_TOLERANCE
        val note = if (differs) {
            val thicker = newPerGram < origPerGram
            "Новая пряжа заметно ${if (thicker) "толще" else "тоньше"} исходной (метраж на грамм отличается на ${Math.round(diff * 100)}%). " +
                "Расход мы посчитали по метражу, но размеры изделия изменятся: свяжите образец новой пряжей " +
                "и пересчитайте изделие по новой плотности."
        } else {
            "Пряжа примерно той же толщины. Всё равно свяжите образец: плотность может отличаться."
        }
        return Calc.Ok(Substitution(ceilSafe(meters), ceilSafe(gramsExact), skeins, differs, note))
    }

    /** Вверх до целого, но 99,9999999 (ошибка дробей) не считаем лишней единицей. */
    private fun ceilSafe(x: Double): Int = ceil(x - 1e-9).toInt()

    fun skeinsWord(n: Int) = "$n ${plural(n, "моток", "мотка", "мотков")}"
}
