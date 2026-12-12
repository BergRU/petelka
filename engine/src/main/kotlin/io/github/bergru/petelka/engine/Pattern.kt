// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import kotlin.math.roundToInt

/**
 * Общий вид любого изделия. Интерфейс приложения ничего не знает о конкретных шапках и носках:
 * он рисует форму по [Pattern.inputs], зовёт [Pattern.calculate] и показывает [PatternResult].
 * Новое изделие = новый объект, реализующий [Pattern], и строчка в [Patterns.all].
 */
enum class Craft(val title: String) { KNIT("Спицы"), CROCHET("Крючок") }

/** Поле формы. [section] — заголовок группы полей; поля одной группы идут подряд. */
sealed interface InputSpec {
    val id: String
    val section: String
    val label: String
    val hint: String?
    val terms: List<String>
    /** Показывать поле только при выбранном варианте другого поля. null — всегда. */
    val showIf: ShowIf?
}

/**
 * Условие видимости: поле видно, если в выборе [choiceId] выбран один из [values].
 * Скрытое поле не проверяется и не показывается; в compute его читать нельзя.
 */
data class ShowIf(val choiceId: String, val values: Set<String>) {
    constructor(choiceId: String, vararg values: String) : this(choiceId, values.toSet())
}

/** Видно ли поле при этих значениях формы. Пустое значение выбора = его вариант по умолчанию. */
fun InputSpec.isVisible(raw: Map<String, String>, inputs: List<InputSpec>): Boolean {
    val cond = showIf ?: return true
    val choice = inputs.firstOrNull { it.id == cond.choiceId } as? ChoiceInput ?: return true
    val value = raw[cond.choiceId]?.takeIf { v -> choice.options.any { it.id == v } } ?: choice.default
    return value in cond.values
}

/** Числовое поле. Проверка диапазона общая; тексты ошибок — для новичка, с подсказкой, что делать. */
data class NumberInput(
    override val id: String,
    override val section: String,
    override val label: String,
    val unit: String,
    val range: ClosedFloatingPointRange<Double>,
    val missing: String,
    val outOfRange: String,
    override val hint: String? = null,
    override val terms: List<String> = emptyList(),
    /** Целое число (петли, повторы) — дробное значение будет ошибкой. */
    val integer: Boolean = false,
    override val showIf: ShowIf? = null,
) : InputSpec

data class Option(val id: String, val title: String)

/** Выбор из нескольких вариантов (кнопки в ряд). Значение — [Option.id]. */
data class ChoiceInput(
    override val id: String,
    override val section: String,
    override val label: String,
    val options: List<Option>,
    val default: String,
    override val hint: String? = null,
    override val terms: List<String> = emptyList(),
    override val showIf: ShowIf? = null,
) : InputSpec {
    init {
        require(options.any { it.id == default }) { "вариант по умолчанию $default не из списка поля $id" }
    }
}

/** Готовый набор значений («Взрослый M», «Носок 38 размера»): заполняет поля одной кнопкой. */
data class Preset(val title: String, val values: Map<String, String>)

/** Проверенные значения формы. Достаются по id поля; непроверенное поле — ошибка программиста. */
class Values(private val raw: Map<String, String>, private val specs: Map<String, InputSpec>) {
    fun num(id: String): Double = parseNumber(raw[id].orEmpty()) ?: error("поле $id не заполнено, скрыто или не проверено")
    fun int(id: String): Int = num(id).roundToInt()
    fun choice(id: String): String {
        val spec = specs[id] as? ChoiceInput ?: error("поле $id — не выбор")
        return raw[id]?.takeIf { v -> spec.options.any { it.id == v } } ?: spec.default
    }
    fun gauge(): Gauge = Gauge(num(Inputs.STITCHES), num(Inputs.ROWS))
}

interface Pattern {
    /** Постоянный id: по нему сохраняются проекты, менять нельзя. */
    val id: String
    val craft: Craft
    val title: String
    /** Одна строка под названием на главном экране. */
    val hint: String
    /** false — изделие видно на главном экране с пометкой «скоро», открыть нельзя. */
    val ready: Boolean get() = true
    /** Пара предложений над формой: что это за изделие и что понадобится. */
    val intro: String get() = ""
    val inputs: List<InputSpec>
    val presets: List<Preset> get() = emptyList()
    val presetsLabel: String get() = "Подставить размер"

    /**
     * Полный рабочий пример значений всех полей (с плотностью). Обязателен для готового изделия:
     * общий тест считает его и проверяет результат, а в форме он заполняется кнопкой «Пример».
     */
    val example: Map<String, String> get() = emptyMap()

    /** Расчёт по уже проверенным значениям. Ошибки сочетаний полей возвращайте через [invalid]. */
    fun compute(v: Values): Calc<PatternResult>

    fun calculate(raw: Map<String, String>): Calc<PatternResult> {
        val errors = validateInputs(inputs, raw)
        if (errors.isNotEmpty()) return Calc.Invalid(errors)
        return compute(Values(raw, inputs.associateBy { it.id }))
    }

    /** Значения по умолчанию для выборов — чтобы форма открывалась с разумными вариантами. */
    fun defaults(): Map<String, String> = inputs.filterIsInstance<ChoiceInput>().associate { it.id to it.default }
}

/** Ключ ошибки, не привязанной к одному полю: показывается над кнопкой «Рассчитать». */
const val GENERAL_ERROR = ""

fun invalid(field: String, message: String): Calc.Invalid = Calc.Invalid(mapOf(field to message))

fun validateInputs(inputs: List<InputSpec>, raw: Map<String, String>): Map<String, String> = buildMap {
    for (spec in inputs) {
        if (spec !is NumberInput || !spec.isVisible(raw, inputs)) continue
        val text = raw[spec.id].orEmpty()
        val value = parseNumber(text)
        when {
            text.isBlank() -> put(spec.id, spec.missing)
            value == null -> put(spec.id, "Здесь нужно число, например 22 или 22,5.")
            value !in spec.range -> put(spec.id, spec.outOfRange)
            spec.integer && value != Math.floor(value) -> put(spec.id, "Здесь нужно целое число.")
        }
    }
}

/** Готовые поля, которые повторяются в разных изделиях. */
object Inputs {
    const val STITCHES = "st10"
    const val ROWS = "row10"
    const val GAUGE_SECTION = "Плотность вязания"

    /** Плотность для спиц. [pattern] — каким узором вязать образец («гладью», «резинкой»). */
    fun knitGauge(pattern: String = "основным узором изделия"): List<NumberInput> = listOf(
        NumberInput(
            STITCHES, GAUGE_SECTION, "Петель в 10 см", "петель", 5.0..60.0,
            missing = "Сколько петель в 10 см образца? Как связать образец — в подсказке «Плотность и образец».",
            outOfRange = "Обычно от 5 (очень толстая пряжа) до 60 (очень тонкая). Перепроверьте образец.",
            hint = "Свяжите образец $pattern той пряжей и спицами, которыми будете вязать изделие.",
            terms = listOf("gauge"),
        ),
        NumberInput(
            ROWS, GAUGE_SECTION, "Рядов в 10 см", "рядов", 5.0..80.0,
            missing = "Сколько рядов в 10 см образца?",
            outOfRange = "Обычно от 5 до 80 рядов в 10 см. Перепроверьте образец.",
        ),
    )

    /** Плотность для крючка. [stitch] — каким столбиком вязать образец, в творительном падеже. */
    fun crochetGauge(stitch: String = "столбиками без накида"): List<NumberInput> = listOf(
        NumberInput(
            STITCHES, GAUGE_SECTION, "Столбиков в 10 см", "столб.", 3.0..45.0,
            missing = "Сколько столбиков в 10 см образца? Как связать образец — в подсказке «Плотность и образец».",
            outOfRange = "Обычно от 3 до 45 столбиков в 10 см. Перепроверьте образец.",
            hint = "Свяжите образец $stitch той пряжей и тем крючком, которыми будете вязать изделие.",
            terms = listOf("gauge"),
        ),
        NumberInput(
            ROWS, GAUGE_SECTION, "Рядов в 10 см", "рядов", 2.0..60.0,
            missing = "Сколько рядов в 10 см образца?",
            outOfRange = "Обычно от 2 до 60 рядов в 10 см. Перепроверьте образец.",
        ),
    )
}

// ───────────────────────────── результат ─────────────────────────────

data class PatternResult(
    /** Главное крупно: «Наберите 120 петель». */
    val headline: String,
    /** Строка под главным: из чего состоит работа. */
    val summary: String,
    val steps: List<Step>,
    val schematics: List<Schematic> = emptyList(),
    val tables: List<RowTable> = emptyList(),
    /** Площадь полотна в см² (все детали, один слой) — для расчёта пряжи. null — не считаем. */
    val fabricAreaCm2: Double? = null,
    /** Предупреждения: «шапка выйдет плотной», «округлили до кратного 4». */
    val notes: List<String> = emptyList(),
)

/**
 * Порядная таблица. Если у строки есть [TableRow.row], счётчик рядов в проекте подскажет,
 * что делать в этом ряду. [TableRow.highlight] — выделить строку (ряд с убавками и т. п.).
 */
data class RowTable(val title: String, val note: String?, val columns: List<String>, val rows: List<TableRow>)
data class TableRow(val cells: List<String>, val highlight: Boolean = false, val row: Int? = null)

/** Точка выкройки в сантиметрах: x вправо, y вверх от нижнего края. */
data class Pt(val x: Double, val y: Double)

enum class Axis { WIDTH, HEIGHT }

/**
 * Размерная линия. HEIGHT рисуется справа от детали (участок по y от [from] до [to]),
 * WIDTH — под деталью (участок по x). Несколько HEIGHT подряд складываются в одну шкалу.
 */
data class Dim(val text: String, val from: Double, val to: Double, val axis: Axis)

/** Часть детали. [tone]: 0 — основное полотно, 1 — резинка/планка/край, 2 — светлая часть (макушка, мысок). */
data class Region(val outline: List<Pt>, val tone: Int = 0)

/** Одна деталь выкройки в настоящих пропорциях. */
data class Schematic(
    val title: String,
    val regions: List<Region>,
    val dims: List<Dim> = emptyList(),
    val caption: String? = null,
)

/** Прямоугольник для выкройки — частый случай. */
fun rect(x0: Double, y0: Double, x1: Double, y1: Double): List<Pt> =
    listOf(Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1))
