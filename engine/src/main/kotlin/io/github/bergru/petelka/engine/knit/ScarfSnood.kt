// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** Чётное число рядов не меньше 2: платочная кайма складывается из гребешков по два ряда. 0 см → 0 рядов. */
internal fun evenEdgeRows(rows: Int, cm: Double): Int =
    if (cm <= 0.0) 0 else maxOf(2, (rows / 2.0).roundToInt() * 2)

/** «а, б и в»: фраза из непустых частей. */
internal fun joinParts(parts: List<String>): String = when (parts.size) {
    0 -> ""
    1 -> parts[0]
    else -> parts.dropLast(1).joinToString(", ") + " и " + parts.last()
}

internal fun roundsWord(n: Int) = "$n ${plural(n, "круг", "круга", "кругов")}"

/** Из чего состоит работа: «кайма 6 + узор 408 + кайма 6» или «только узор 408». */
internal fun layoutSummary(edge: Int, body: Int): String =
    if (edge > 0) "кайма $edge + узор $body + кайма $edge" else "только узор $body"

data class ScarfInput(
    val gauge: Gauge,
    val kind: ScarfSnood.Kind,
    val widthCm: Double,
    val lengthCm: Double,
    val repeat: Int,
    val extra: Int,
    val border: Int,
    val edgeCm: Double,
)

data class ScarfPlan(
    val input: ScarfInput,
    val stitches: Int,
    /** Сколько раз повторяется раппорт в ряду. */
    val repeats: Int,
    /** Кромочные петли с каждой стороны (у снуда 0). */
    val border: Int,
    /** Добавочные петли для симметрии (у снуда 0). */
    val extra: Int,
    val widthCm: Double,
    val lengthCm: Double,
    val totalRows: Int,
    val edgeRows: Int,
    val bodyRows: Int,
) {
    val gauge: Gauge get() = input.gauge
    val snood: Boolean get() = input.kind != ScarfSnood.Kind.SCARF
}

/** Шарф поворотными рядами и снуд по кругу. */
object ScarfSnood : Pattern {
    override val id = "knit_scarf_snood"
    override val craft = Craft.KNIT
    override val title = "Шарф и снуд"
    override val hint = "Размер и раппорт узора"
    override val intro = "Шарф вяжется туда и обратно, снуд — по кругу без шва. Узор вы выбираете сами: " +
        "приложение считает, сколько петель набрать, чтобы узор сошёлся ровно. Понадобятся спицы и " +
        "круговые спицы для снуда."

    enum class Kind(val title: String) {
        SCARF("Шарф"), SNOOD("Снуд в один оборот"), SNOOD2("Снуд в два оборота"),
    }

    const val KIND = "kind"
    const val WIDTH = "width"
    const val LENGTH = "length"
    const val REPEAT = "repeat"
    const val EXTRA = "extra"
    const val BORDER = "border"
    const val EDGE = "edge"

    override val inputs = Inputs.knitGauge("узором, которым будете вязать") + listOf(
        ChoiceInput(
            KIND, "Изделие", "Что вяжем", Kind.entries.map { Option(it.name, it.title) }, Kind.SCARF.name,
            hint = "Снуд — шарф-кольцо. В один оборот он как хомут, в два оборота намотан на шею дважды.",
        ),
        NumberInput(
            WIDTH, "Размер", "Ширина шарфа или высота снуда", "см", 4.0..80.0,
            missing = "Введите ширину шарфа или высоту снуда в сантиметрах.",
            outOfRange = "Обычно от 4 до 80 см. Шарф — 15–25 см, снуд — 20–35 см.",
        ),
        NumberInput(
            LENGTH, "Размер", "Длина шарфа или окружность снуда", "см", 20.0..300.0,
            missing = "Введите длину шарфа или окружность снуда в сантиметрах.",
            outOfRange = "Обычно от 20 до 300 см. Шарф — 120–190 см, снуд-хомут — 55–70 см по окружности.",
            hint = "У снуда это длина по кругу, то есть всего вокруг, а не длина в сложенном виде.",
        ),
        NumberInput(
            REPEAT, "Узор", "Раппорт узора", "петель", 1.0..40.0,
            missing = "Сколько петель в одном повторе узора? Если узор без повторов (гладь, резинка 1×1) — введите 1 или 2.",
            outOfRange = "В раппорте бывает от 1 до 40 петель.",
            hint = "Раппорт — группа петель, которая повторяется в ряду. Для резинки 2×2 это 4 петли.",
            integer = true, terms = listOf("scarf_repeat"),
        ),
        NumberInput(
            EXTRA, "Узор", "Добавочные петли для симметрии", "петель", 0.0..20.0,
            missing = "Введите число добавочных петель (0, если не нужны).",
            outOfRange = "Добавочных петель бывает от 0 до 20.",
            hint = "Несколько петель в конце ряда, чтобы узор слева и справа выглядел одинаково.",
            integer = true, showIf = ShowIf(KIND, "SCARF"),
        ),
        NumberInput(
            BORDER, "Края", "Кромка по бокам шарфа", "петель", 0.0..12.0,
            missing = "Введите число кромочных петель с каждой стороны (0, если не нужны).",
            outOfRange = "Кромка бывает от 0 до 12 петель с каждой стороны. Обычно 3.",
            hint = "Платочные петли вдоль длинных краёв: шарф не заворачивается.",
            integer = true, terms = listOf("garter"), showIf = ShowIf(KIND, "SCARF"),
        ),
        NumberInput(
            EDGE, "Края", "Платочная кайма по краям", "см", 0.0..10.0,
            missing = "Введите ширину каймы (0, если не нужна).",
            outOfRange = "Кайма бывает от 0 до 10 см. Обычно 2–3 см.",
            hint = "Шарф: кайма на обоих концах. Снуд: кайма по верхнему и нижнему краю.",
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "20", Inputs.ROWS to "28", KIND to Kind.SCARF.name, WIDTH to "20", LENGTH to "150",
        REPEAT to "8", EXTRA to "1", BORDER to "3", EDGE to "2",
    )

    // Размеры — обычная практика: шарф 15–25 см шириной и 120–190 см длиной; снуд-хомут по шее
    // с запасом (окружность 55–70 см), снуд в два оборота около 130 см по кругу.
    override val presetsLabel = "Подставить размер"
    override val presets = listOf(
        Preset("Шарф взрослый 20 × 170 см", mapOf(KIND to Kind.SCARF.name, WIDTH to "20", LENGTH to "170")),
        Preset("Шарф детский 15 × 110 см", mapOf(KIND to Kind.SCARF.name, WIDTH to "15", LENGTH to "110")),
        Preset("Шарф широкий 30 × 180 см", mapOf(KIND to Kind.SCARF.name, WIDTH to "30", LENGTH to "180")),
        Preset("Снуд-хомут 25 см, окружность 60 см", mapOf(KIND to Kind.SNOOD.name, WIDTH to "25", LENGTH to "60")),
        Preset("Снуд детский 20 см, окружность 50 см", mapOf(KIND to Kind.SNOOD.name, WIDTH to "20", LENGTH to "50")),
        Preset("Снуд в два оборота 25 см, окружность 130 см", mapOf(KIND to Kind.SNOOD2.name, WIDTH to "25", LENGTH to "130")),
    )

    override fun compute(v: Values): Calc<PatternResult> {
        val kind = Kind.valueOf(v.choice(KIND))
        val input = ScarfInput(
            v.gauge(), kind, v.num(WIDTH), v.num(LENGTH),
            v.int(REPEAT),
            if (kind == Kind.SCARF) v.int(EXTRA) else 0, if (kind == Kind.SCARF) v.int(BORDER) else 0, v.num(EDGE),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: ScarfInput): Calc<ScarfPlan> {
        val g = input.gauge
        val scarf = input.kind == Kind.SCARF
        val repeat = input.repeat
        val stitches: Int
        val repeats: Int
        val border: Int
        val extra: Int
        val totalRows: Int
        if (scarf) {
            border = input.border
            extra = input.extra
            val avail = input.widthCm * g.stitchesPerCm - extra - 2 * border
            if (avail < repeat / 2.0) {
                return invalid(
                    WIDTH,
                    "На такую ширину не хватает петель: кромка и добавочные петли занимают почти всё. " +
                        "Увеличьте ширину или уменьшите кромку, добавочные петли или раппорт.",
                )
            }
            repeats = maxOf(1, (avail / repeat).roundToInt())
            stitches = repeats * repeat + extra + 2 * border
            totalRows = g.rowsFor(input.lengthCm)
        } else {
            border = 0
            extra = 0
            repeats = maxOf(1, (input.lengthCm * g.stitchesPerCm / repeat).roundToInt())
            stitches = repeats * repeat
            totalRows = g.rowsFor(input.widthCm)
        }
        if (totalRows < 2) {
            return invalid(if (scarf) LENGTH else WIDTH, "По такой плотности размер выходит меньше двух рядов. Проверьте размер и плотность.")
        }
        val edgeRows = evenEdgeRows(g.rowsFor(input.edgeCm), input.edgeCm)
        val bodyRows = totalRows - 2 * edgeRows
        if (bodyRows < 1) {
            return invalid(EDGE, "Кайма занимает всю высоту. Уменьшите кайму или увеличьте размер.")
        }
        return Calc.Ok(
            ScarfPlan(
                input, stitches, repeats, border, extra,
                g.cmOfStitches(stitches), if (scarf) g.cmOfRows(totalRows) else g.cmOfStitches(stitches),
                totalRows, edgeRows, bodyRows,
            )
        )
    }

    fun result(p: ScarfPlan): PatternResult {
        val i = p.input
        val g = p.gauge
        val notes = buildList {
            val want = if (p.snood) i.lengthCm else i.widthCm
            val got = p.widthCm
            if (abs(got - want) > want * 0.05) {
                add("Из-за раппорта ${if (p.snood) "окружность" else "ширина"} вышла ${fmtCm(got)} см вместо ${fmtCm(want)} см.")
            }
            if (i.kind == Kind.SNOOD && i.lengthCm > 90) add("Для одного оборота окружность ${fmtCm(i.lengthCm)} см великовата: возможно, вам нужен снуд в два оборота.")
            if (i.kind == Kind.SNOOD2 && i.lengthCm < 100) add("Для двух оборотов окружность обычно от 110 см. Сейчас ${fmtCm(i.lengthCm)} см.")
        }
        val area = if (p.snood) p.widthCm * g.cmOfRows(p.totalRows) else p.widthCm * p.lengthCm
        return PatternResult(
            headline = "Наберите ${stitchesWord(p.stitches)}",
            summary = if (p.snood) {
                "и провяжите по кругу ${roundsWord(p.totalRows)}: ${layoutSummary(p.edgeRows, p.bodyRows)}."
            } else {
                "и провяжите ${rowsWord(p.totalRows)}: ${layoutSummary(p.edgeRows, p.bodyRows)}."
            },
            steps = describe(p),
            schematics = listOf(schematic(p)),
            fabricAreaCm2 = area,
            notes = notes,
        )
    }

    private fun schematic(p: ScarfPlan): Schematic {
        val g = p.gauge
        val h = g.cmOfRows(p.totalRows)
        val e = g.cmOfRows(p.edgeRows)
        // Полотно рисуем в натуральную величину: шарф целиком, снуд — сложенным пополам.
        val w = if (p.snood) p.widthCm / 2 else p.widthCm
        val bw = if (p.snood) 0.0 else g.cmOfStitches(p.border)
        val regions = buildList {
            if (p.edgeRows > 0) add(Region(rect(0.0, 0.0, w, e), tone = 1))
            if (bw > 0) add(Region(rect(0.0, e, bw, h - e), tone = 1))
            add(Region(rect(bw, e, w - bw, h - e), tone = 0))
            if (bw > 0) add(Region(rect(w - bw, e, w, h - e), tone = 1))
            if (p.edgeRows > 0) add(Region(rect(0.0, h - e, w, h), tone = 1))
        }
        val dims = if (p.snood) {
            listOf(
                Dim("высота ${fmtCm(h)} см · ${p.totalRows} кр.", 0.0, h, Axis.HEIGHT),
                Dim("сложенный пополам ${fmtCm(w)} см · ${p.stitches} п. по кругу", 0.0, w, Axis.WIDTH),
            )
        } else {
            listOf(
                Dim("длина ${fmtCm(h)} см · ${p.totalRows} р.", 0.0, h, Axis.HEIGHT),
                Dim("ширина ${fmtCm(w)} см · ${p.stitches} п.", 0.0, w, Axis.WIDTH),
            )
        }
        return Schematic(
            title = "Выкройка",
            regions = regions,
            dims = dims,
            caption = if (p.snood) "Снуд лежит сложенным пополам; в кольце вдвое больше." else null,
        )
    }

    private fun layoutParts(p: ScarfPlan, patternLine: String): List<String> = listOfNotNull(
        if (p.border > 0) "${p.border} ${plural(p.border, "кромочная петля", "кромочные петли", "кромочных петель")} с каждой стороны" else null,
        patternLine,
        if (p.extra > 0) "${p.extra} ${plural(p.extra, "добавочная петля", "добавочные петли", "добавочных петель")} для симметрии" else null,
    )

    private fun rowParts(p: ScarfPlan, patternLine: String): List<String> = listOfNotNull(
        if (p.border > 0) "${stitchesWord(p.border)} лицевыми (кромка)" else null,
        "узор: $patternLine",
        if (p.extra > 0) "${stitchesWord(p.extra)} для симметрии" else null,
        if (p.border > 0) "снова ${stitchesWord(p.border)} лицевыми (кромка)" else null,
    )

    private fun describe(p: ScarfPlan): List<Step> {
        val i = p.input
        val e = p.edgeRows
        val bodyFrom = e + 1
        val bodyTo = e + p.bodyRows
        val patternLine = "${p.repeats} ${plural(p.repeats, "раз", "раза", "раз")} по ${stitchesWord(i.repeat)} (раппорт)"
        return buildList {
            add(
                Step(
                    "Что получится",
                    if (p.snood) {
                        "${i.kind.title}: окружность ${fmtCm(p.widthCm)} см, высота ${fmtCm(p.gauge.cmOfRows(p.totalRows))} см. " +
                            "Всего ${roundsWord(p.totalRows)}. Набор петель считается рядом 0."
                    } else {
                        "Шарф ${fmtCm(p.widthCm)} × ${fmtCm(p.lengthCm)} см. Всего ${rowsWord(p.totalRows)}. " +
                            "Набор петель считается рядом 0."
                    },
                    listOf("gauge", "scarf_repeat"),
                )
            )
            if (p.snood) {
                add(
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.stitches)} на круговые спицы и соедините в круг, не перекручивая набор. " +
                            "Отметьте начало круга маркером. Узор делится на ${p.repeats} ${plural(p.repeats, "раппорт", "раппорта", "раппортов")}.",
                        listOf("cast_on", "circular", "join_round", "marker"),
                    )
                )
                if (e > 0) add(
                    Step(
                        "Нижняя кайма",
                        "Круги 1–$e: платочная вязка по кругу: круг лицевыми, круг изнаночными, и так по очереди. " +
                            "Всего ${roundsWord(e)}.",
                        listOf("garter", "knit", "purl"),
                    )
                )
                add(
                    Step(
                        "Основная часть",
                        "Круги $bodyFrom–$bodyTo: каждый круг вяжите по узору, это $patternLine. " +
                            "Всего ${roundsWord(p.bodyRows)}.",
                        listOf("scarf_repeat"),
                    )
                )
                if (e > 0) add(
                    Step(
                        "Верхняя кайма",
                        "Круги ${bodyTo + 1}–${p.totalRows}: снова платочная вязка по кругу: круг лицевыми, круг изнаночными.",
                        listOf("garter", "knit", "purl"),
                    )
                )
            } else {
                add(
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.stitches)}: ${joinParts(layoutParts(p, patternLine))}. " +
                            "Работа туда и обратно.",
                        listOf("cast_on", "flat", "scarf_repeat"),
                    )
                )
                if (e > 0) add(
                    Step(
                        "Кайма в начале",
                        "Ряды 1–$e: все петли лицевыми. Всего ${rowsWord(e)} (около ${fmtCm(p.gauge.cmOfRows(e))} см).",
                        listOf("garter", "knit"),
                    )
                )
                add(
                    Step(
                        "Основная часть",
                        "Ряды $bodyFrom–$bodyTo (${rowsWord(p.bodyRows)}): в каждом ряду " +
                            "${joinParts(rowParts(p, patternLine))}. Всего в ряду ${p.stitches}." +
                            (if (p.extra > 0) " Добавочные петли вяжите по началу узора." else "") +
                            " Если узор — лицевая гладь, то на лицевых рядах узорные петли лицевые, а на изнаночных рядах " +
                            "(чётных) — изнаночные; кромочные петли всегда лицевые.",
                        listOf("scarf_repeat", "garter", "flat"),
                    )
                )
                if (e > 0) add(
                    Step(
                        "Кайма в конце",
                        "Ряды ${bodyTo + 1}–${p.totalRows}: все петли лицевыми, как в начале.",
                        listOf("garter", "knit"),
                    )
                )
            }
            add(Step("Закрытие", "Закройте все петли не туго: край не должен стягивать полотно.", listOf("bind_off")))
            add(
                Step(
                    "Отделка",
                    if (i.kind == Kind.SNOOD2) {
                        "Спрячьте кончики нитей, проведите влажно-тепловую обработку. Носите, надев на шею дважды."
                    } else {
                        "Спрячьте кончики нитей и проведите влажно-тепловую обработку."
                    },
                    listOf("ends", "blocking"),
                )
            )
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val SCARF_TERMS: List<Term> = listOf(
    Term(
        "scarf_repeat", "Раппорт узора",
        "Группа петель, которая в ряду повторяется несколько раз. Резинка 2×2 — раппорт 4 петли " +
            "(2 лицевые, 2 изнаночные). Чтобы узор сошёлся, число петель между краями должно делиться на раппорт; " +
            "если нужно, добавляют несколько «добавочных» петель, чтобы узор выглядел одинаково с обоих краёв."
    ),
)
