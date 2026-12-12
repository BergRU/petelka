// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.roundsWord
import io.github.bergru.petelka.engine.*
import kotlin.math.roundToInt

data class BlanketInput(
    val gauge: Gauge,
    val mode: Blanket.Mode,
    val widthCm: Double,
    val lengthCm: Double,
    val borderCm: Double,
    val repeat: Int,
    val extra: Int,
    val strips: Int,
)

data class BlanketPlan(
    val input: BlanketInput,
    /** Целиком: петель в ряду. Полосами: петель в одной полосе. */
    val stitches: Int,
    val repeats: Int,
    /** Платочные петли каймы с каждой стороны (целиком) или 0. */
    val borderStitches: Int,
    /** Рядов каймы сверху и снизу (чётное число) или 0. */
    val edgeRows: Int,
    /** Рядов узорной части (целиком) или рядов полосы. */
    val bodyRows: Int,
    val totalRows: Int,
    /** Итоговая ширина и длина готового пледа, см. */
    val widthCm: Double,
    val lengthCm: Double,
    /** Полосами: сколько петель набрать по краю при подборе каймы, и сколько будет на спицах в конце. */
    val pickUp: Int,
    val borderFinal: Int,
    /** Полосами: петель по ширине (нижняя и верхняя стороны) и по длине (каждая боковая) при наборе каймы. */
    val pickWidth: Int = 0,
    val pickSide: Int = 0,
)

/** Плед целиком поворотными рядами на длинных круговых спицах или отдельными полосами с последующей каймой. */
object Blanket : Pattern {
    override val id = "knit_blanket"
    override val craft = Craft.KNIT
    override val title = "Плед"
    override val hint = "Плед полотном или из полос, с каймой"
    override val intro = "Плед можно связать целиком одним полотном на длинных круговых спицах (вяжут туда и обратно) " +
        "или отдельными полосами, которые потом сшивают: так легче нести работу и нужны спицы покороче."

    enum class Mode(val title: String) { WHOLE("Целиком"), STRIPS("Полосами") }

    /** Больше такого числа петель в ряду целиком вязать неудобно: предлагаем полосы. */
    const val MANY_STITCHES = 300

    const val MODE = "mode"
    const val WIDTH = "width"
    const val LENGTH = "length"
    const val BORDER = "border"
    const val REPEAT = "repeat"
    const val EXTRA = "extra"
    const val STRIPS = "strips"

    override val inputs = Inputs.knitGauge("узором пледа") + listOf(
        ChoiceInput(
            MODE, "Как вяжем", "Способ", Mode.entries.map { Option(it.name, it.title) }, Mode.WHOLE.name,
            hint = "Целиком — одно большое полотно. Полосами — несколько узких полос, потом шов и кайма вокруг.",
            terms = listOf("seam", "pick_up"),
        ),
        NumberInput(
            STRIPS, "Как вяжем", "Число полос", "шт.", 2.0..20.0,
            missing = "Сколько полос вяжем? Например, 4.",
            outOfRange = "Полос бывает от 2 до 20.",
            integer = true, showIf = ShowIf(MODE, "STRIPS"),
        ),
        NumberInput(
            WIDTH, "Размер", "Ширина пледа", "см", 30.0..300.0,
            missing = "Введите ширину пледа в сантиметрах или выберите размер в списке.",
            outOfRange = "Ширина пледа обычно от 30 до 300 см.",
        ),
        NumberInput(
            LENGTH, "Размер", "Длина пледа", "см", 30.0..300.0,
            missing = "Введите длину пледа в сантиметрах или выберите размер в списке.",
            outOfRange = "Длина пледа обычно от 30 до 300 см.",
        ),
        NumberInput(
            BORDER, "Край", "Платочная кайма вокруг", "см", 0.0..15.0,
            missing = "Введите ширину каймы (0, если не нужна).",
            outOfRange = "Кайма бывает от 0 до 15 см. Обычно 3–5 см.",
            hint = "Кайма платочной вязкой по всему периметру: плед ровно лежит и не закручивается.",
            terms = listOf("garter"),
        ),
        NumberInput(
            REPEAT, "Узор", "Раппорт узора", "петель", 1.0..40.0,
            missing = "Сколько петель в одном повторе узора? Для глади или резинки 1×1 — 1 или 2.",
            outOfRange = "В раппорте бывает от 1 до 40 петель.",
            integer = true, terms = listOf("scarf_repeat"),
        ),
        NumberInput(
            EXTRA, "Узор", "Добавочные петли для симметрии", "петель", 0.0..20.0,
            missing = "Введите число добавочных петель (0, если не нужны).",
            outOfRange = "Добавочных петель бывает от 0 до 20.",
            integer = true,
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "20", Inputs.ROWS to "28", MODE to Mode.WHOLE.name, STRIPS to "4",
        WIDTH to "100", LENGTH to "140", BORDER to "4", REPEAT to "8", EXTRA to "1",
    )

    // Размеры округлены по типичным размерам постельных принадлежностей и пледов на рынке:
    // коляска 75×95, детское одеяло 110×140, плед на диван 130×170, полуторное 140×205,
    // двуспальное 172×205, «евро» 200×220.
    override val presetsLabel = "Подставить размер"
    override val presets = listOf(
        Preset("Для коляски 75 × 95 см", mapOf(WIDTH to "75", LENGTH to "95", BORDER to "3")),
        Preset("Детский 110 × 140 см", mapOf(WIDTH to "110", LENGTH to "140", BORDER to "4")),
        Preset("На диван 130 × 170 см", mapOf(WIDTH to "130", LENGTH to "170", BORDER to "5")),
        Preset("Полуторный 140 × 205 см", mapOf(WIDTH to "140", LENGTH to "205", BORDER to "5")),
        Preset("Двуспальный 172 × 205 см", mapOf(WIDTH to "172", LENGTH to "205", BORDER to "5")),
        Preset("Евро 200 × 220 см", mapOf(WIDTH to "200", LENGTH to "220", BORDER to "5")),
    )

    override fun compute(v: Values): Calc<PatternResult> {
        val input = BlanketInput(
            v.gauge(), Mode.valueOf(v.choice(MODE)), v.num(WIDTH), v.num(LENGTH), v.num(BORDER),
            v.int(REPEAT), v.int(EXTRA),
            if (v.choice(MODE) == Mode.STRIPS.name) v.int(STRIPS) else 0,
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: BlanketInput): Calc<BlanketPlan> {
        val g = input.gauge
        val hasBorder = input.borderCm > 0
        val edgeRows = evenEdgeRows(g.rowsFor(input.borderCm), input.borderCm)
        if (input.mode == Mode.WHOLE) {
            val b = if (hasBorder) maxOf(2, (input.borderCm * g.stitchesPerCm).roundToInt()) else 0
            val avail = input.widthCm * g.stitchesPerCm - input.extra - 2 * b
            if (avail < input.repeat / 2.0) {
                return invalid(WIDTH, "На такую ширину не хватает петель: кайма и добавочные петли занимают почти всё. Увеличьте ширину или уменьшите кайму.")
            }
            val repeats = maxOf(1, (avail / input.repeat).roundToInt())
            val stitches = repeats * input.repeat + input.extra + 2 * b
            val total = g.rowsFor(input.lengthCm)
            val body = total - 2 * edgeRows
            if (body < 1) return invalid(BORDER, "Кайма занимает всю длину. Уменьшите кайму или увеличьте длину.")
            return Calc.Ok(
                BlanketPlan(input, stitches, repeats, b, edgeRows, body, total, g.cmOfStitches(stitches), g.cmOfRows(total), 0, 0)
            )
        }
        // Полосами: по краю каждой полосы по одной шовной петле; кайма набирается вокруг после сшивания.
        val n = input.strips
        val innerW = input.widthCm - 2 * input.borderCm
        val innerL = input.lengthCm - 2 * input.borderCm
        if (innerW <= 0) return invalid(BORDER, "Кайма с двух сторон шире самого пледа. Уменьшите кайму.")
        if (innerL <= 0) return invalid(BORDER, "Кайма с двух сторон длиннее самого пледа. Уменьшите кайму.")
        // Шов «матрац» уходит в припуск: по одной петле на каждый из N−1 швов (половина от каждой из двух
        // соседних полос) и по половине петли на двух внешних краях, которые уходят в кайму: всего N петель.
        val perStrip = (innerW * g.stitchesPerCm + n) / n - 2 - input.extra
        if (perStrip < input.repeat / 2.0) {
            return invalid(STRIPS, "Полос слишком много для такой ширины: на полосу не хватает петель. Возьмите меньше полос.")
        }
        val repeats = maxOf(1, (perStrip / input.repeat).roundToInt())
        val s = repeats * input.repeat + input.extra + 2
        val rows = g.rowsFor(innerL)
        if (rows < 1) return invalid(LENGTH, "По такой плотности длина выходит меньше одного ряда. Проверьте размер и плотность.")
        val effective = n * s - n
        // По длине петель столько, сколько уместилось бы в этой длине по ширине: длина в см × петель в см.
        val pickLong = (rows * g.stitchesPerCm / g.rowsPerCm).roundToInt()
        val pick = 2 * effective + 2 * pickLong
        val finalSt = pick + 4 * edgeRows
        val ba = if (hasBorder) g.cmOfRows(edgeRows) else 0.0
        return Calc.Ok(
            BlanketPlan(
                input, s, repeats, 0, edgeRows, rows, rows, g.cmOfStitches(effective) + 2 * ba,
                g.cmOfRows(rows) + 2 * ba, pick, finalSt, effective, pickLong,
            )
        )
    }

    fun result(p: BlanketPlan): PatternResult {
        val i = p.input
        val g = i.gauge
        val whole = i.mode == Mode.WHOLE
        val notes = buildList {
            if (whole && p.stitches > MANY_STITCHES) {
                add("В ряду ${p.stitches} петель: полотно тяжёлое и неудобное. Попробуйте способ «Полосами»: полоса вяжется на обычных спицах, а потом их сшивают.")
            }
            if (whole) add("Леска круговых спиц должна быть не короче 80 см; при ширине более 100 см берите 120–150 см.")
            if (!whole) add("Шов «матрац» уходит в припуск (около одной петли на шов), это уже учтено в размере.")
            if (kotlin.math.abs(p.widthCm - i.widthCm) > i.widthCm * 0.05) {
                add("Из-за раппорта ширина вышла ${fmtCm(p.widthCm)} см вместо ${fmtCm(i.widthCm)} см.")
            }
        }
        val area = p.widthCm * p.lengthCm
        return PatternResult(
            headline = if (whole) "Наберите ${stitchesWord(p.stitches)}" else "Наберите ${stitchesWord(p.stitches)} на каждую из ${i.strips} ${plural(i.strips, "полосы", "полос", "полос")}",
            summary = if (whole) {
                "и провяжите ${rowsWord(p.totalRows)}: ${layoutSummary(p.edgeRows, p.bodyRows)}."
            } else {
                "по ${rowsWord(p.totalRows)} на полосу, потом сшейте" +
                    (if (p.edgeRows > 0) " и свяжите кайму вокруг: ${roundsWord(p.edgeRows)}." else ".")
            },
            steps = describe(p),
            schematics = listOf(schematic(p)),
            fabricAreaCm2 = area,
            notes = notes,
        )
    }

    private fun schematic(p: BlanketPlan): Schematic {
        val w = p.widthCm
        val l = p.lengthCm
        val i = p.input
        val g = i.gauge
        val b = if (i.borderCm > 0) g.cmOfRows(p.edgeRows) else 0.0
        val regions = buildList {
            add(Region(rect(0.0, 0.0, w, l), tone = 1))
            if (i.mode == Mode.WHOLE) {
                add(Region(rect(b, b, w - b, l - b), tone = 0))
            } else {
                val inner = w - 2 * b
                val each = inner / i.strips
                for (k in 0 until i.strips) {
                    add(Region(rect(b + k * each, b, b + (k + 1) * each, l - b), tone = if (k % 2 == 0) 0 else 2))
                }
            }
        }
        return Schematic(
            title = "Выкройка",
            regions = regions,
            dims = listOf(
                Dim("длина ${fmtCm(l)} см", 0.0, l, Axis.HEIGHT),
                Dim("ширина ${fmtCm(w)} см", 0.0, w, Axis.WIDTH),
            ),
            caption = if (i.mode == Mode.WHOLE) "Кайма платочной вязкой — по всему периметру." else "Полосы разного оттенка — отдельные детали; кайма набирается вокруг после сшивания.",
        )
    }

    private fun layoutParts(p: BlanketPlan, patternLine: String): List<String> = listOfNotNull(
        if (p.borderStitches > 0) "${p.borderStitches} ${plural(p.borderStitches, "платочная петля", "платочные петли", "платочных петель")} с каждой стороны" else null,
        patternLine,
        if (p.input.extra > 0) "${p.input.extra} ${plural(p.input.extra, "добавочная петля", "добавочные петли", "добавочных петель")} для симметрии" else null,
    )

    private fun rowParts(p: BlanketPlan, patternLine: String): List<String> = listOfNotNull(
        if (p.borderStitches > 0) "${stitchesWord(p.borderStitches)} лицевыми (кайма)" else null,
        "узор: $patternLine",
        if (p.input.extra > 0) "${stitchesWord(p.input.extra)} для симметрии" else null,
        if (p.borderStitches > 0) "снова ${stitchesWord(p.borderStitches)} лицевыми (кайма)" else null,
    )

    private fun describe(p: BlanketPlan): List<Step> {
        val i = p.input
        val g = i.gauge
        val e = p.edgeRows
        val patternLine = "${p.repeats} ${plural(p.repeats, "раз", "раза", "раз")} по ${stitchesWord(i.repeat)}"
        return buildList {
            add(
                Step(
                    "Что получится",
                    "Плед ${fmtCm(p.widthCm)} × ${fmtCm(p.lengthCm)} см, способ: ${i.mode.title.lowercase()}. " +
                        "Набор петель считается рядом 0.",
                    listOf("gauge", "scarf_repeat"),
                )
            )
            if (i.mode == Mode.WHOLE) {
                add(
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.stitches)} на длинные круговые спицы и вяжите туда и обратно: " +
                            "${joinParts(layoutParts(p, patternLine))}.",
                        listOf("cast_on", "circular", "flat", "garter"),
                    )
                )
                if (e > 0) add(
                    Step(
                        "Кайма в начале",
                        "Ряды 1–$e: все петли лицевыми (${rowsWord(e)}, около ${fmtCm(g.cmOfRows(e))} см).",
                        listOf("garter", "knit"),
                    )
                )
                add(
                    Step(
                        "Основная часть",
                        "Ряды ${e + 1}–${e + p.bodyRows} (${rowsWord(p.bodyRows)}): в каждом ряду " +
                            "${joinParts(rowParts(p, patternLine))}." +
                            (if (p.borderStitches > 0) " Боковая кайма получится сама." else "") +
                            " Если узор — лицевая гладь, то на лицевых рядах узорные петли лицевые, а на изнаночных рядах " +
                            "(чётных) — изнаночные; платочные петли каймы всегда лицевые.",
                        listOf("scarf_repeat", "garter", "flat"),
                    )
                )
                if (e > 0) add(
                    Step(
                        "Кайма в конце",
                        "Ряды ${e + p.bodyRows + 1}–${p.totalRows}: все петли лицевыми, как в начале.",
                        listOf("garter", "knit"),
                    )
                )
                add(Step("Закрытие", "Закройте петли не туго, чтобы край не стягивал плед.", listOf("bind_off")))
            } else {
                add(
                    Step(
                        "Полосы",
                        "Свяжите ${i.strips} ${plural(i.strips, "одинаковую полосу", "одинаковые полосы", "одинаковых полос")}. " +
                            "Каждая: наберите ${stitchesWord(p.stitches)} " +
                            "(${joinParts(listOfNotNull("по одной шовной петле по краям", patternLine, if (i.extra > 0) "${stitchesWord(i.extra)} для симметрии" else null))}). " +
                            "Ряды 1–${p.totalRows}: первую петлю каждого ряда снимайте на правую спицу как изнаночную, " +
                            "нить перед работой, последнюю провязывайте лицевой; остальные петли — по узору " +
                            "(для лицевой глади: на лицевых рядах лицевые, на изнаночных — изнаночные). Закройте петли.",
                        listOf("cast_on", "scarf_repeat", "bind_off"),
                    )
                )
                add(
                    Step(
                        "Сшивание",
                        "Сложите полосы рядом лицом вверх и сшейте швом «матрац» по краевым петлям. Швов: ${i.strips - 1}.",
                        listOf("seam"),
                    )
                )
                if (e > 0) {
                    add(
                        Step(
                            "Кайма вокруг",
                            "Круговыми спицами наберите по краю пледа примерно ${stitchesWord(p.pickUp)}: " +
                                "по нижней стороне около ${p.pickWidth}, по боковой около ${p.pickSide}, по верхней около ${p.pickWidth}, " +
                                "по второй боковой около ${p.pickSide}. Точное число не важно: набирайте равномерно " +
                                "и сверяйтесь с длиной стороны. Последнюю набранную петлю каждой стороны " +
                                "отметьте маркером: это угловая петля, всего 4 маркера. Вяжите по кругу платочной вязкой, " +
                                "круги 1–$e: нечётные круги лицевыми, чётные изнаночными. В каждом нечётном круге делайте накид " +
                                "по обе стороны от угловой петли (перед ней и после неё); в чётном круге накид вяжите " +
                                "изнаночной. Углы получатся с аккуратными дырочками. К концу на спицах будет примерно " +
                                "${p.borderFinal} ${plural(p.borderFinal, "петля", "петли", "петель")}. Закройте петли.",
                            listOf("pick_up", "garter", "yo", "bind_off"),
                        )
                    )
                }
            }
            add(Step("Отделка", "Спрячьте кончики нитей и расправьте плед при влажно-тепловой обработке.", listOf("ends", "blocking")))
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val BLANKET_TERMS: List<Term> = emptyList()
