// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.Option
import io.github.bergru.petelka.engine.Preset
import io.github.bergru.petelka.engine.fmtCm

/*
 * Размерная таблица для свитеров и других изделий на корпус. Общая для спиц и крючка.
 *
 * Источник: размерные признаки типовых фигур по ГОСТ 31396-2009 (женщины, мужчины) и по ГОСТ 17916-86 /
 * ГОСТ 31396 для детей (рост 80-164 см), округлённые до 0,5 см; длины и глубина проймы - типовые
 * значения для трикотажных изделий из распространённых таблиц для вязания. Это ориентиры:
 * живая мерка всегда точнее, поэтому все поля можно поправить руками.
 */

/** Для кого размер: от этого зависит заголовок в списке размеров. */
enum class BodyGroup(val title: String) { WOMEN("Женские"), MEN("Мужские"), KIDS("Детские") }

/**
 * Мерки одного размера, см.
 * - [chestCm] обхват груди фигуры (по самым выступающим точкам);
 * - [lengthCm] длина готового изделия от плеча у шеи до низа;
 * - [neckCm] обхват горловины готового изделия по краю (должна пройти голова, поэтому он больше шеи);
 * - [neckWidthCm] ширина горловины по прямой от плеча до плеча (для деталей по выкройке);
 * - [sleeveCm] длина рукава от подмышки до запястья по внутреннему шву;
 * - [bicepsCm] обхват плеча (бицепса) руки; [wristCm] обхват запястья;
 * - [armholeCm] глубина проймы: от линии плеча до подмышки;
 * - [shoulderCm] ширина плеч изделия от шва до шва.
 */
data class BodySize(
    val group: BodyGroup,
    val title: String,
    val chestCm: Double,
    val lengthCm: Double,
    val neckCm: Double,
    val neckWidthCm: Double,
    val sleeveCm: Double,
    val bicepsCm: Double,
    val wristCm: Double,
    val armholeCm: Double,
    val shoulderCm: Double,
)

private fun w(size: Int, chest: Int, len: Double, neck: Double, nw: Double, sl: Double, bic: Double, wr: Double, arm: Double, sh: Double) =
    BodySize(BodyGroup.WOMEN, "Женский $size (грудь $chest)", chest.toDouble(), len, neck, nw, sl, bic, wr, arm, sh)

private fun m(size: Int, chest: Int, len: Double, neck: Double, nw: Double, sl: Double, bic: Double, wr: Double, arm: Double, sh: Double) =
    BodySize(BodyGroup.MEN, "Мужской $size (грудь $chest)", chest.toDouble(), len, neck, nw, sl, bic, wr, arm, sh)

private fun k(height: Int, chest: Int, len: Double, neck: Double, nw: Double, sl: Double, bic: Double, wr: Double, arm: Double, sh: Double) =
    BodySize(BodyGroup.KIDS, "Ребёнок, рост $height (грудь $chest)", chest.toDouble(), len, neck, nw, sl, bic, wr, arm, sh)

val BODY_SIZES: List<BodySize> = listOf(
    w(42, 84, 58.0, 48.0, 16.0, 43.0, 26.0, 15.0, 19.0, 35.0),
    w(44, 88, 59.0, 49.0, 16.0, 43.0, 27.0, 15.5, 20.0, 36.0),
    w(46, 92, 60.0, 50.0, 17.0, 44.0, 28.0, 16.0, 20.5, 37.0),
    w(48, 96, 61.0, 51.0, 17.0, 44.0, 29.0, 16.0, 21.0, 38.0),
    w(50, 100, 62.0, 52.0, 17.5, 45.0, 30.0, 16.5, 22.0, 39.0),
    w(52, 104, 63.0, 53.0, 18.0, 45.0, 31.0, 17.0, 22.5, 40.0),
    w(54, 108, 64.0, 54.0, 18.0, 45.0, 32.5, 17.5, 23.0, 41.0),
    w(56, 112, 65.0, 55.0, 18.5, 46.0, 34.0, 18.0, 24.0, 42.0),
    m(46, 92, 66.0, 54.0, 18.0, 47.0, 30.0, 17.5, 23.0, 42.0),
    m(48, 96, 67.0, 55.0, 18.0, 47.0, 31.0, 18.0, 24.0, 43.0),
    m(50, 100, 68.0, 56.0, 18.5, 48.0, 32.0, 18.0, 24.5, 44.0),
    m(52, 104, 69.0, 57.0, 19.0, 48.0, 33.0, 18.5, 25.0, 45.0),
    m(54, 108, 70.0, 58.0, 19.0, 49.0, 34.0, 19.0, 25.5, 46.0),
    m(56, 112, 71.0, 59.0, 19.5, 49.0, 35.0, 19.5, 26.0, 47.0),
    m(58, 116, 72.0, 60.0, 20.0, 50.0, 36.0, 20.0, 26.5, 48.0),
    k(80, 50, 32.0, 38.0, 12.0, 20.0, 16.0, 11.0, 13.0, 24.0),
    k(92, 54, 36.0, 40.0, 13.0, 24.0, 17.0, 12.0, 14.0, 26.0),
    k(104, 58, 40.0, 42.0, 13.5, 29.0, 18.0, 12.5, 15.5, 28.0),
    k(116, 62, 44.0, 44.0, 14.0, 33.0, 19.0, 13.0, 17.0, 30.0),
    k(128, 66, 48.0, 46.0, 14.5, 37.0, 20.5, 14.0, 18.0, 32.0),
    k(140, 72, 52.0, 48.0, 15.0, 41.0, 22.0, 15.0, 19.0, 34.0),
    k(152, 78, 56.0, 50.0, 16.0, 44.0, 24.0, 15.5, 20.0, 36.0),
    k(164, 84, 60.0, 51.0, 16.0, 47.0, 25.0, 16.0, 21.0, 38.0),
)

/**
 * Свобода облегания. Запас считается долей мерки, поэтому для малыша и взрослого он разумный:
 * [chestPct] - прибавка к обхвату груди, [sleevePct] - к обхвату плеча.
 */
enum class Ease(val title: String, val chestPct: Double, val sleevePct: Double, val hint: String) {
    TIGHT("Облегающий", 0.04, 0.08, "сидит по фигуре, почти без запаса"),
    STRAIGHT("Прямой", 0.10, 0.16, "обычная посадка, немного свободы"),
    LOOSE("Свободный", 0.18, 0.28, "заметно свободнее фигуры"),
    OVERSIZE("Оверсайз", 0.28, 0.40, "очень свободный, мешковатый"),
    ;

    /** Запас к обхвату груди в сантиметрах. */
    fun chestEaseCm(chestCm: Double): Double = chestCm * chestPct

    /** Запас к обхвату плеча в сантиметрах. */
    fun sleeveEaseCm(bicepsCm: Double): Double = bicepsCm * sleevePct
}

/** Идентификаторы общих полей свитеров. Изделие берёт нужные из [SweaterInputs]. */
object SweaterFields {
    const val CHEST = "chest"
    const val EASE = "ease"
    const val LENGTH = "length"
    const val ARMHOLE = "armhole"
    const val NECK = "neck"
    const val NECK_WIDTH = "neck_w"
    const val SLEEVE = "sleeve"
    const val BICEPS = "biceps"
    const val WRIST = "wrist"
    const val SHOULDER = "shoulder"
    const val SECTION = "Размер"
}

/** Готовые поля формы для свитеров: везде одни и те же подписи, диапазоны и тексты ошибок. */
object SweaterInputs {
    private const val S = SweaterFields.SECTION

    fun chest() = NumberInput(
        SweaterFields.CHEST, S, "Обхват груди", "см", 40.0..160.0,
        missing = "Введите обхват груди или выберите размер в списке.",
        outOfRange = "Обхват груди бывает от 40 см (малыш) до 160 см.",
        hint = "Это мерка фигуры, не изделия. Ленту ведите горизонтально по самым выступающим точкам груди и под лопатками.",
    )

    fun ease() = ChoiceInput(
        SweaterFields.EASE, "Фасон", "Как сидит",
        Ease.entries.map { Option(it.name, it.title) }, Ease.STRAIGHT.name,
        hint = "Запас к обхвату: облегающий 4 %, прямой 10 %, свободный 18 %, оверсайз 28 %.",
    )

    fun length() = NumberInput(
        SweaterFields.LENGTH, S, "Длина изделия", "см", 25.0..100.0,
        missing = "Введите длину свитера от плеча до низа.",
        outOfRange = "Длина свитера обычно от 25 до 100 см.",
        hint = "Мерка от точки у основания шеи на плече вниз до нужного низа.",
    )

    fun armhole() = NumberInput(
        SweaterFields.ARMHOLE, S, "Глубина проймы", "см", 10.0..40.0,
        missing = "Введите глубину проймы.",
        outOfRange = "Глубина проймы обычно от 10 до 40 см.",
        hint = "От линии плеча до подмышки. Чем свободнее свитер, тем глубже пройма.",
    )

    fun neck() = NumberInput(
        SweaterFields.NECK, S, "Обхват горловины", "см", 30.0..80.0,
        missing = "Введите обхват горловины или выберите размер в списке.",
        outOfRange = "Обхват горловины бывает от 30 до 80 см.",
        hint = "По краю готовой горловины. Голова должна проходить: у взрослого не меньше 48 см.",
    )

    fun neckWidth() = NumberInput(
        SweaterFields.NECK_WIDTH, S, "Ширина горловины", "см", 8.0..30.0,
        missing = "Введите ширину горловины.",
        outOfRange = "Ширина горловины обычно от 8 до 30 см.",
        hint = "По прямой от одного плечевого шва до другого.",
    )

    fun sleeve() = NumberInput(
        SweaterFields.SLEEVE, S, "Длина рукава", "см", 12.0..80.0,
        missing = "Введите длину рукава от подмышки до запястья.",
        outOfRange = "Длина рукава обычно от 12 до 80 см.",
        hint = "Внутренний шов: от подмышки до косточки запястья.",
    )

    fun biceps() = NumberInput(
        SweaterFields.BICEPS, S, "Обхват плеча", "см", 12.0..60.0,
        missing = "Введите обхват плеча или выберите размер в списке.",
        outOfRange = "Обхват плеча бывает от 12 до 60 см.",
        hint = "В самом широком месте руки у подмышки.",
    )

    fun wrist() = NumberInput(
        SweaterFields.WRIST, S, "Обхват запястья", "см", 8.0..30.0,
        missing = "Введите обхват запястья или выберите размер в списке.",
        outOfRange = "Обхват запястья бывает от 8 до 30 см.",
    )

    fun shoulder() = NumberInput(
        SweaterFields.SHOULDER, S, "Ширина плеч", "см", 20.0..60.0,
        missing = "Введите ширину плеч.",
        outOfRange = "Ширина плеч обычно от 20 до 60 см.",
        hint = "Между краями плеч (там, где будут плечевые швы и начинается рукав).",
    )
}

/**
 * Пресеты для формы: подставляют только те поля из [fields], которые есть в изделии.
 * Свобода облегания не трогается - её выбирают отдельно.
 */
fun bodyPresets(fields: Set<String>): List<Preset> = BODY_SIZES.map { s ->
    val all = mapOf(
        SweaterFields.CHEST to s.chestCm, SweaterFields.LENGTH to s.lengthCm,
        SweaterFields.ARMHOLE to s.armholeCm, SweaterFields.NECK to s.neckCm,
        SweaterFields.NECK_WIDTH to s.neckWidthCm, SweaterFields.SLEEVE to s.sleeveCm,
        SweaterFields.BICEPS to s.bicepsCm, SweaterFields.WRIST to s.wristCm,
        SweaterFields.SHOULDER to s.shoulderCm,
    )
    Preset(s.title, all.filterKeys { it in fields }.mapValues { fmtCm(it.value) })
}
