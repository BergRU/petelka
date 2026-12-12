// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.yarn

import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.parseNumber
import io.github.bergru.petelka.engine.validateInputs
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Расчёт пряжи. Две задачи: сколько пряжи нужно по образцу ([Yarn.usage]) и сколько взять
 * другой пряжи вместо исходной ([Yarn.replace]). Все числа приходят строками из полей формы,
 * ошибки привязаны к id поля.
 *
 * Оценки «по метражу и площади без образца» здесь нет сознательно: расход зависит от узора и
 * плотности вязания, и без образца цифра может ошибиться в полтора-два раза.
 */
object Yarn {
    // поля «Сколько нужно пряжи»
    const val SAMPLE_G = "sample_g"
    const val SAMPLE_W = "sample_w"
    const val SAMPLE_H = "sample_h"
    const val AREA_W = "area_w"
    const val AREA_H = "area_h"
    const val AREA = "area"
    const val SKEIN_G = "skein_g"
    const val SKEIN_M = "skein_m"
    const val RESERVE = "reserve"

    // поля «Замена пряжи»
    const val ORIG_M100 = "orig_m100"
    const val NEW_M100 = "new_m100"
    const val NEED_G = "need_g"
    const val NEED_SKEINS = "need_skeins"
    const val ORIG_SKEIN_G = "orig_skein_g"
    const val NEW_SKEIN_G = "new_skein_g"

    /** Запас по умолчанию, %. */
    const val DEFAULT_RESERVE_PERCENT = 10.0

    /** Замена считается «другой толщины», если метраж расходится больше чем на эту долю. */
    const val THICKNESS_TOLERANCE = 0.20

    private const val MAX_GRAMS_PER_CM2 = 0.5
    private const val MAX_METERS_PER_GRAM = 20.0

    private const val S1 = "Образец"
    private const val S2 = "Изделие"
    private const val S3 = "Мотки"
    private const val S4 = "Исходная пряжа"
    private const val S5 = "Новая пряжа"

    val sampleGrams = NumberInput(
        SAMPLE_G, S1, "Вес образца", "г", 0.1..500.0,
        missing = "Взвесьте образец и впишите вес в граммах, например 8 или 8,5.",
        outOfRange = "Вес образца — от 0,1 до 500 г. Проверьте, что взвесили именно образец, а не весь моток.",
        hint = "Взвесьте образец на кухонных весах, лучше с точностью до грамма или точнее.",
        terms = listOf("yarn_sample"),
    )
    val sampleWidth = NumberInput(
        SAMPLE_W, S1, "Ширина образца", "см", 1.0..100.0,
        missing = "Измерьте ширину образца в сантиметрах.",
        outOfRange = "Ширина образца — от 1 до 100 см. Обычно образец около 10–20 см.",
    )
    val sampleHeight = NumberInput(
        SAMPLE_H, S1, "Высота образца", "см", 1.0..100.0,
        missing = "Измерьте высоту образца в сантиметрах.",
        outOfRange = "Высота образца — от 1 до 100 см. Обычно образец около 10–20 см.",
    )
    val areaWidth = NumberInput(
        AREA_W, S2, "Ширина изделия", "см", 1.0..1000.0,
        missing = "Впишите ширину изделия в сантиметрах или площадь целиком.",
        outOfRange = "Ширина изделия — от 1 до 1000 см.",
    )
    val areaHeight = NumberInput(
        AREA_H, S2, "Длина изделия", "см", 1.0..1000.0,
        missing = "Впишите длину изделия в сантиметрах или площадь целиком.",
        outOfRange = "Длина изделия — от 1 до 1000 см.",
    )
    val areaTotal = NumberInput(
        AREA, S2, "Площадь изделия", "см²", 1.0..1_000_000.0,
        missing = "Впишите площадь изделия в квадратных сантиметрах.",
        outOfRange = "Площадь изделия — от 1 до 1 000 000 см² (это 100 м²).",
    )
    val skeinGrams = NumberInput(
        SKEIN_G, S3, "Вес одного мотка", "г", 1.0..2000.0,
        missing = "Впишите вес одного мотка из ярлыка, например 50 или 100.",
        outOfRange = "Вес мотка — от 1 до 2000 г. Обычно 50 или 100 г.",
        terms = listOf("yarn_skein_weight"),
    )
    val skeinMeters = NumberInput(
        SKEIN_M, S3, "Метров в одном мотке (если знаете)", "м", 1.0..10_000.0,
        missing = "Впишите метры из ярлыка или оставьте поле пустым.",
        outOfRange = "Метраж мотка — от 1 до 10 000 м. Проверьте ярлык.",
        hint = "Нужно только чтобы узнать, сколько метров нити уйдёт. Можно не заполнять.",
        terms = listOf("yarn_meterage"),
    )
    val reservePercent = NumberInput(
        RESERVE, S2, "Запас", "%", 0.0..100.0,
        missing = "Впишите запас в процентах, например 10, или оставьте поле пустым.",
        outOfRange = "Запас — от 0 до 100 процентов. Обычно хватает 10.",
        hint = "Если оставить пустым, возьмём 10 %.",
        terms = listOf("yarn_reserve"),
    )

    val origMeterage = NumberInput(
        ORIG_M100, S4, "Метраж исходной пряжи", "м в 100 г", 30.0..1500.0,
        missing = "Впишите, сколько метров в 100 г исходной пряжи. Это написано на ярлыке.",
        outOfRange = "Метраж обычно от 30 до 1500 м в 100 г. Если на ярлыке метры на 50 г, умножьте на два.",
        terms = listOf("yarn_meterage"),
    )
    val newMeterage = NumberInput(
        NEW_M100, S5, "Метраж новой пряжи", "м в 100 г", 30.0..1500.0,
        missing = "Впишите, сколько метров в 100 г новой пряжи. Это написано на ярлыке.",
        outOfRange = "Метраж обычно от 30 до 1500 м в 100 г. Если на ярлыке метры на 50 г, умножьте на два.",
        terms = listOf("yarn_meterage"),
    )
    val needGrams = NumberInput(
        NEED_G, S4, "Сколько нужно исходной пряжи", "г", 1.0..100_000.0,
        missing = "Впишите, сколько граммов исходной пряжи нужно по описанию, или укажите мотки.",
        outOfRange = "Нужное количество — от 1 до 100 000 г.",
    )
    val needSkeins = NumberInput(
        NEED_SKEINS, S4, "Или мотков исходной пряжи", "шт.", 0.5..1000.0,
        missing = "Впишите число мотков или граммы.",
        outOfRange = "Число мотков — от 0,5 до 1000.",
    )
    val origSkeinGrams = NumberInput(
        ORIG_SKEIN_G, S4, "Вес мотка исходной пряжи", "г", 1.0..2000.0,
        missing = "Чтобы перевести мотки в граммы, впишите вес одного мотка исходной пряжи.",
        outOfRange = "Вес мотка — от 1 до 2000 г. Обычно 50 или 100 г.",
        terms = listOf("yarn_skein_weight"),
    )
    val newSkeinGrams = NumberInput(
        NEW_SKEIN_G, S5, "Вес мотка новой пряжи (если знаете)", "г", 1.0..2000.0,
        missing = "Впишите вес мотка новой пряжи или оставьте поле пустым.",
        outOfRange = "Вес мотка — от 1 до 2000 г. Обычно 50 или 100 г.",
        hint = "Нужен, чтобы посчитать мотки. Если пусто, покажем только граммы.",
        terms = listOf("yarn_skein_weight"),
    )

    /** Все поля расхода (площадь — одним из двух способов). */
    val usageInputs: List<NumberInput> = listOf(
        sampleGrams, sampleWidth, sampleHeight, areaWidth, areaHeight, areaTotal,
        reservePercent, skeinGrams, skeinMeters,
    )
    val replaceInputs: List<NumberInput> = listOf(
        origMeterage, needGrams, needSkeins, origSkeinGrams, newMeterage, newSkeinGrams,
    )

    // ───────────────────────── расход ─────────────────────────

    data class Usage(
        /** Вес образца на квадратный сантиметр, г/см². */
        val gramsPerCm2: Double,
        val areaCm2: Double,
        val reservePercent: Double,
        /** Граммы без запаса. */
        val baseGrams: Double,
        /** Граммы с запасом. */
        val grams: Double,
        val skeins: Int,
        /** Метры с запасом; null, если метраж мотка не задан. */
        val meters: Double?,
        val notes: List<String>,
    )

    /**
     * Расход по образцу. Площадь — либо [AREA], либо [AREA_W] × [AREA_H] (если [AREA] пусто).
     * Запас [RESERVE] пуст — 10 %. Метраж мотка [SKEIN_M] необязателен.
     *
     * граммы = (вес образца / площадь образца) × площадь изделия × (1 + запас/100);
     * мотки = вверх(граммы / вес мотка); метры = граммы × (метры мотка / вес мотка).
     */
    fun usage(raw: Map<String, String>): Calc<Usage> {
        val useArea = !raw[AREA].isNullOrBlank()
        val required = buildList {
            add(sampleGrams); add(sampleWidth); add(sampleHeight)
            if (useArea) add(areaTotal) else { add(areaWidth); add(areaHeight) }
            add(skeinGrams)
        }
        val optional = listOf(reservePercent, skeinMeters).filter { !raw[it.id].isNullOrBlank() }
        val errors = validateInputs(required + optional, raw).toMutableMap()
        if (!useArea && raw[AREA_W].isNullOrBlank() && raw[AREA_H].isNullOrBlank()) {
            errors[AREA_W] = "Впишите ширину и длину изделия в сантиметрах или площадь целиком."
            errors.remove(AREA_H)
        }
        if (errors.isNotEmpty()) return Calc.Invalid(errors)

        fun n(id: String) = parseNumber(raw[id].orEmpty())!!
        // Вязаное полотно тяжелее 0,5 г/см² (5 кг на м²) не бывает: скорее всего, перепутаны граммы или сантиметры.
        if (n(SAMPLE_G) / (n(SAMPLE_W) * n(SAMPLE_H)) > MAX_GRAMS_PER_CM2) {
            return Calc.Invalid(mapOf(SAMPLE_G to "Образец получается слишком тяжёлым для своего размера. Проверьте вес в граммах и размеры в сантиметрах."))
        }
        // Больше 20 м на грамм (2000 м на 100 г) не бывает даже у самой тонкой нити.
        if (raw[SKEIN_M].orEmpty().isNotBlank() && n(SKEIN_M) / n(SKEIN_G) > MAX_METERS_PER_GRAM) {
            return Calc.Invalid(mapOf(SKEIN_M to "Слишком много метров для такого веса мотка. Проверьте ярлык: метры и граммы относятся к одному мотку."))
        }
        val sampleArea = n(SAMPLE_W) * n(SAMPLE_H)
        val area = if (useArea) n(AREA) else n(AREA_W) * n(AREA_H)
        val reserve = if (raw[RESERVE].isNullOrBlank()) DEFAULT_RESERVE_PERCENT else n(RESERVE)
        val perCm2 = n(SAMPLE_G) / sampleArea
        val base = perCm2 * area
        val grams = base * (1 + reserve / 100.0)
        val skeinG = n(SKEIN_G)
        val skeins = ceilSafe(grams / skeinG)
        val meters = if (raw[SKEIN_M].isNullOrBlank()) null else grams * n(SKEIN_M) / skeinG

        val notes = buildList {
            if (sampleArea < 25.0) {
                add("Образец очень маленький: ошибка в измерении сильно влияет на итог. Лучше связать хотя бы 10 на 10 см.")
            }
            if (n(SAMPLE_G) < 3.0) {
                add("Образец очень лёгкий, домашние весы могут ошибаться. Свяжите образец побольше и взвесьте заново.")
            }
            // Вязаное полотно весит примерно 0,005–0,06 г на см² (50–600 г на м²).
            if (perCm2 < 0.005 || perCm2 > 0.06) {
                add("Для вязаного полотна вес образца выглядит необычно. Проверьте вес и размеры образца.")
            }
            if (skeins * skeinG - grams < 0.05 * skeinG) {
                add("Расчёт почти упирается в целый моток. Возьмите ещё один: пряжу из другой партии трудно подобрать по цвету.")
            }
            add("Расчёт верен, если образец связан тем же узором и в той же плотности, что и изделие.")
        }
        return Calc.Ok(Usage(perCm2, area, reserve, base, grams, skeins, meters, notes))
    }

    // ───────────────────────── замена ─────────────────────────

    data class Replacement(
        val neededMeters: Double,
        val newGrams: Double,
        /** null, если вес мотка новой пряжи не задан. */
        val newSkeins: Int?,
        /** Новый метраж / исходный; 1 — одинаковая толщина. */
        val ratio: Double,
        val differsTooMuch: Boolean,
        val notes: List<String>,
    )

    /**
     * Замена пряжи на тот же метраж.
     * метры = нужные граммы × (метраж исходной / 100); граммы новой = метры × 100 / метраж новой.
     * Нужное количество — в граммах [NEED_G] или в мотках [NEED_SKEINS] × [ORIG_SKEIN_G]; граммы главнее.
     */
    fun replace(raw: Map<String, String>): Calc<Replacement> {
        val byGrams = !raw[NEED_G].isNullOrBlank()
        val required = buildList {
            add(origMeterage); add(newMeterage)
            if (byGrams) add(needGrams) else { add(needSkeins); add(origSkeinGrams) }
        }
        val optional = listOf(newSkeinGrams).filter { !raw[it.id].isNullOrBlank() }
        val errors = validateInputs(required + optional, raw).toMutableMap()
        if (!byGrams && raw[NEED_SKEINS].isNullOrBlank()) {
            errors[NEED_SKEINS] = "Впишите, сколько нужно исходной пряжи: граммы или мотки."
            errors.remove(ORIG_SKEIN_G)
        }
        if (errors.isNotEmpty()) return Calc.Invalid(errors)

        fun n(id: String) = parseNumber(raw[id].orEmpty())!!
        val grams = if (byGrams) n(NEED_G) else n(NEED_SKEINS) * n(ORIG_SKEIN_G)
        val meters = grams * n(ORIG_M100) / 100.0
        val newGrams = meters * 100.0 / n(NEW_M100)
        val newSkeins = if (raw[NEW_SKEIN_G].isNullOrBlank()) null else ceilSafe(newGrams / n(NEW_SKEIN_G))
        val ratio = n(NEW_M100) / n(ORIG_M100)
        val tooMuch = abs(ratio - 1.0) > THICKNESS_TOLERANCE
        val notes = buildList {
            if (tooMuch) {
                val word = if (ratio > 1) "тоньше" else "толще"
                add(
                    "Метраж новой пряжи отличается больше чем на 20 %: она заметно $word исходной. " +
                        "Петли и ряды в образце получатся другими, и размеры изделия «уйдут». " +
                        "Свяжите образец новой пряжей, пересчитайте изделие по новой плотности, " +
                        "а потом пересчитайте расход по этому образцу.",
                )
            } else {
                add("Метраж близок, но плотность всё равно проверьте на образце: пряжа с тем же метражом может вязаться иначе.")
            }
            add("Граммы новой пряжи посчитаны без запаса. Если в исходной цифре запаса не было, прибавьте около 10 %.")
        }
        return Calc.Ok(Replacement(meters, newGrams, newSkeins, ratio, tooMuch, notes))
    }

    /** Вверх до целого, но 3,0000000001 из-за ошибки округления не даёт лишнего мотка. */
    private fun ceilSafe(x: Double): Int = ceil(x - 1e-9).roundToInt().coerceAtLeast(1)
}
