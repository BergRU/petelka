// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.*
import kotlin.math.abs

data class BeanieInput(
    val gauge: Gauge,
    val headCm: Double,
    val depthCm: Double,
    val bandCm: Double,
    val fit: Fit,
    val rib: Rib,
    val style: Beanie.Style,
    val top: Beanie.Top,
    val wedges: Int,
)

data class BeaniePlan(
    val input: BeanieInput,
    val castOn: Int,
    val circumferenceCm: Double,
    /** Рядов внутреннего слоя (0 у обычного бини). */
    val innerRows: Int,
    /** Номер ряда сгиба (изнаночный круг) или 0. */
    val foldRow: Int,
    val bandRows: Int,
    val bodyRows: Int,
    val crownRows: Int,
    /** Рядов наружного слоя (резинка + гладь + макушка) — это глубина шапки. */
    val depthRows: Int,
    val firstBandRow: Int,
    val firstCrownRow: Int,
    val totalRows: Int,
    val groupStitches: Int,
    val spaced: Int,
    val crown: List<CrownLine>,
    val finalStitches: Int,
) {
    val gauge: Gauge get() = input.gauge

    /** Ширина наружного слоя в петлях после каждого его ряда: от набора (0) до последнего ряда. */
    fun outerProfile(): List<Int> = List(bandRows + bodyRows + 1) { castOn } + crown.map { it.left }
}

/** Шапки без отворота: бини с резинкой и двойная шапка; макушка клиньями, звёздочкой или стянутая. */
object Beanie : Pattern {
    override val id = "knit_beanie"
    override val craft = Craft.KNIT
    override val title = "Шапки без отворота"
    override val hint = "Бини, двойная шапка, макушка «звёздочкой»"
    override val intro = "Шапка вяжется по кругу. Бини начинается с резинки по низу. У двойной шапки сначала " +
        "вяжется внутренний слой, потом линия сгиба, потом наружный слой. Понадобятся круговые спицы 40 см " +
        "и чулочные спицы того же номера."

    enum class Style(val title: String) { PLAIN("Бини с резинкой"), DOUBLE("Двойная шапка") }
    enum class Top(val title: String) {
        WEDGES("Клинья"), STAR("Звёздочка (6 лучей)"), CINCH("Быстрая, стянутая"),
    }

    val WEDGE_CHOICES = listOf(4, 6, 8)
    private const val MIN_CIRC_FOR_40CM_NEEDLE = 46.0

    /** Внутренний слой короче наружного на столько сантиметров, чтобы подкладка не собиралась складками. */
    private const val INNER_SHORTER_CM = 1.0

    const val HEAD = "head"
    const val DEPTH = "depth"
    const val BAND = "band"
    const val FIT = "fit"
    const val RIB = "rib"
    const val STYLE = "style"
    const val TOP = "top"
    const val WEDGES = "wedges"

    override val inputs = Inputs.knitGauge("резинкой или гладью") + listOf(
        NumberInput(
            HEAD, "Размер", "Обхват головы", "см", 30.0..70.0,
            missing = "Введите обхват головы или выберите размер в списке.",
            outOfRange = "Обхват головы бывает от 30 см (младенец) до 70 см.",
            hint = "Сантиметровую ленту ведите по лбу над бровями и по самой выпуклой части затылка.",
        ),
        NumberInput(
            DEPTH, "Размер", "Глубина шапки", "см", 8.0..35.0,
            missing = "Введите глубину шапки или выберите размер в списке.",
            outOfRange = "Глубина шапки обычно от 8 до 35 см.",
            hint = "От линии бровей через макушку до верха головы. Резинка по низу входит в эту глубину.",
        ),
        NumberInput(
            BAND, "Размер", "Высота резинки по низу", "см", 1.0..12.0,
            missing = "Введите высоту резинки по низу.",
            outOfRange = "Резинка по низу бывает от 1 до 12 см. Обычно 3–5 см.",
        ),
        ChoiceInput(FIT, "Фасон", "Как сидит", Fit.entries.map { Option(it.name, it.title) }, Fit.REGULAR.name),
        ChoiceInput(
            STYLE, "Фасон", "Какая шапка", Style.entries.map { Option(it.name, it.title) }, Style.PLAIN.name,
            hint = "Двойная шапка вяжется в два слоя, внутри мягкая подкладка: теплее, но пряжи уйдёт вдвое больше.",
            terms = listOf("beanie_fold"),
        ),
        ChoiceInput(
            RIB, "Фасон", "Резинка по низу", Rib.entries.map { Option(it.name, it.title) }, Rib.RIB_2X2.name,
            terms = listOf("rib1", "rib2"),
        ),
        ChoiceInput(
            TOP, "Макушка", "Вид макушки", Top.entries.map { Option(it.name, it.title) }, Top.WEDGES.name,
            hint = "Клинья — аккуратная круглая макушка. Звёздочка — шесть лучей, вяжется быстрее. " +
                "Стянутая — самая быстрая, макушка выходит чуть острее.",
            terms = listOf("wedge", "beanie_star", "beanie_cinch"),
        ),
        ChoiceInput(
            WEDGES, "Макушка", "Клиньев (только для клиньев)", WEDGE_CHOICES.map { Option("$it", "$it") }, "8",
            hint = "Чем больше клиньев, тем круглее и ниже макушка. Для начала хорошо подходит 8.",
            terms = listOf("wedge"),
            showIf = ShowIf(TOP, "WEDGES"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "30", HEAD to "56", DEPTH to "21", BAND to "4",
        FIT to Fit.REGULAR.name, STYLE to Style.PLAIN.name, RIB to Rib.RIB_2X2.name,
        TOP to Top.WEDGES.name, WEDGES to "8",
    )

    /** Высота резинки бини по низу: малышам ниже, взрослым 4–5 см (обычная практика, не высота отворота). */
    fun bandFor(headCm: Double): Double = when {
        headCm < 44 -> 2.0
        headCm < 50 -> 3.0
        headCm < 55 -> 4.0
        else -> 5.0
    }

    override val presetsLabel = "Подставить размер по возрасту"
    override val presets = HEAD_SIZES.map {
        Preset(
            "${it.title} — ${fmtCm(it.headCm)} см",
            mapOf(HEAD to fmtCm(it.headCm), DEPTH to fmtCm(it.depthCm), BAND to fmtCm(bandFor(it.headCm))),
        )
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = BeanieInput(
            v.gauge(), v.num(HEAD), v.num(DEPTH), v.num(BAND),
            Fit.valueOf(v.choice(FIT)), Rib.valueOf(v.choice(RIB)),
            Style.valueOf(v.choice(STYLE)), Top.valueOf(v.choice(TOP)),
            if (v.choice(TOP) == Top.WEDGES.name) v.choice(WEDGES).toInt() else 8,
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    private fun groupsOf(i: BeanieInput) = when (i.top) { Top.WEDGES -> i.wedges; Top.STAR -> 6; Top.CINCH -> 8 }

    fun plan(input: BeanieInput): Calc<BeaniePlan> {
        val gauge = input.gauge
        val groups = groupsOf(input)
        val multiple = lcm(input.rib.multiple, groups)
        val castOn = roundToMultiple(input.headCm * (1 + input.fit.ease) * gauge.stitchesPerCm, multiple)
        val groupStitches = castOn / groups

        val depthRows = maxOf(1, gauge.rowsFor(input.depthCm))
        val spaced: Int
        val crownRows: Int
        when (input.top) {
            Top.WEDGES -> {
                if (groupStitches < 3) return invalid(
                    HEAD,
                    "Петель слишком мало, чтобы разделить макушку на $groups клиньев. " +
                        "Выберите меньше клиньев или более тонкую пряжу.",
                )
                spaced = Crown.wedgeSpaced(groupStitches, depthRows)
                crownRows = groupStitches - 1 + spaced
            }
            Top.STAR -> {
                if (groupStitches < 3) return invalid(
                    HEAD,
                    "Петель слишком мало для звёздочки из 6 лучей. Выберите макушку клиньями или более тонкую пряжу.",
                )
                spaced = 0
                crownRows = groupStitches - 1
            }
            Top.CINCH -> {
                if (groupStitches < 4) return invalid(
                    HEAD,
                    "Петель слишком мало для стянутой макушки. Выберите макушку клиньями или более тонкую пряжу.",
                )
                spaced = 0
                crownRows = 4
            }
        }
        val bandRows = maxOf(1, gauge.rowsFor(input.bandCm))
        val bodyRows = depthRows - bandRows - crownRows
        if (bodyRows < 0) {
            val needCm = fmtCm(gauge.cmOfRows(bandRows + crownRows))
            val advice = if (input.top == Top.WEDGES) {
                "Увеличьте глубину, уменьшите резинку или выберите больше клиньев."
            } else {
                "Увеличьте глубину или уменьшите резинку."
            }
            return invalid(DEPTH, "Резинка и макушка вместе займут около $needCm см, а глубина меньше. $advice")
        }
        val double = input.style == Style.DOUBLE
        val innerRows = if (double) maxOf(1, depthRows - gauge.rowsFor(INNER_SHORTER_CM)) else 0
        val foldRow = if (double) innerRows + 1 else 0
        val offset = if (double) innerRows + 1 else 0
        val firstCrownRow = offset + bandRows + bodyRows + 1
        val crown = when (input.top) {
            Top.WEDGES -> Crown.wedges(firstCrownRow, castOn, groups, spaced)
            Top.STAR -> Crown.star(firstCrownRow, castOn, 6)
            Top.CINCH -> Crown.cinch(firstCrownRow, castOn)
        }
        return Calc.Ok(
            BeaniePlan(
                input, castOn, gauge.cmOfStitches(castOn), innerRows, foldRow, bandRows, bodyRows, crownRows,
                depthRows, offset + 1, firstCrownRow, offset + depthRows, groupStitches, spaced, crown,
                crown.last().left,
            )
        )
    }

    fun result(p: BeaniePlan): PatternResult {
        val g = p.gauge
        val double = p.input.style == Style.DOUBLE
        val outerArea = p.outerProfile().drop(1).sumOf { g.cmOfStitches(it) } / g.rowsPerCm
        val innerArea = if (double) g.cmOfStitches(p.castOn) * (p.innerRows + 1) / g.rowsPerCm else 0.0
        val notes = buildList {
            if (double) add("Двойная шапка: пряжи уйдёт примерно вдвое больше, чем на обычную.")
            if (p.input.top == Top.CINCH) add("Стянутая макушка выходит чуть острее круглой: на плотной пряже это почти незаметно.")
        }
        return PatternResult(
            headline = "Наберите ${stitchesWord(p.castOn)}",
            summary = if (double) {
                "и провяжите ${rowsWord(p.totalRows)}: подкладка ${p.innerRows}, сгиб 1, резинка ${p.bandRows}, " +
                    "гладь ${p.bodyRows}, макушка ${p.crownRows}."
            } else {
                "и провяжите ${rowsWord(p.totalRows)}: резинка ${p.bandRows}, гладь ${p.bodyRows}, макушка ${p.crownRows}."
            },
            steps = describe(p),
            schematics = schematics(p),
            tables = listOf(
                RowTable(
                    title = "Макушка по рядам",
                    note = "Строки с убавками выделены. Ряды без убавок вяжутся лицевыми.",
                    columns = listOf("Ряд", "Что делать", "Петель"),
                    rows = p.crown.map {
                        TableRow(
                            listOf("${it.row}", crownAction(p, it), "${it.left}"),
                            highlight = it.decreases > 0,
                            row = it.row,
                        )
                    },
                )
            ),
            fabricAreaCm2 = outerArea + innerArea,
            notes = notes,
        )
    }

    private fun crownAction(p: BeaniePlan, line: CrownLine): String = when {
        line.decreases == 0 -> "все петли лицевыми"
        p.input.top == Top.CINCH -> "весь круг: по две петли вместе (−${line.decreases})"
        p.input.top == Top.STAR -> "у каждого из 6 маркеров две вместе (−${line.decreases})"
        else -> "у каждого маркера две вместе (−${line.decreases})"
    }

    private fun schematics(p: BeaniePlan): List<Schematic> {
        val g = p.gauge
        val half = p.circumferenceCm / 2
        val profile = p.outerProfile()
        fun w(r: Int) = half * profile[r] / p.castOn
        fun y(r: Int) = g.cmOfRows(r)
        fun band(from: Int, to: Int): List<Pt> {
            val left = (from..to).map { r -> Pt((half - w(r)) / 2, y(r)) }
            val right = (to downTo from).map { r -> Pt((half + w(r)) / 2, y(r)) }
            return left + right
        }
        val bandTop = p.bandRows
        val bodyTop = p.bandRows + p.bodyRows
        val outer = Schematic(
            title = if (p.input.style == Style.DOUBLE) "Наружный слой" else "Выкройка",
            regions = listOfNotNull(
                Region(band(0, bandTop), tone = 1),
                if (p.bodyRows > 0) Region(band(bandTop, bodyTop), tone = 0) else null,
                Region(band(bodyTop, p.depthRows), tone = 2),
            ),
            dims = listOfNotNull(
                Dim("резинка ${fmtCm(g.cmOfRows(p.bandRows))} см · ${p.bandRows} р.", 0.0, y(bandTop), Axis.HEIGHT),
                if (p.bodyRows > 0) Dim("гладь ${fmtCm(g.cmOfRows(p.bodyRows))} см · ${p.bodyRows} р.", y(bandTop), y(bodyTop), Axis.HEIGHT) else null,
                Dim("макушка ${fmtCm(g.cmOfRows(p.crownRows))} см · ${p.crownRows} р.", y(bodyTop), y(p.depthRows), Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенная · набор ${p.castOn} п.", 0.0, half, Axis.WIDTH),
            ),
            caption = "Шапка сложена пополам. Контур макушки построен по таблице убавок.",
        )
        if (p.input.style != Style.DOUBLE) return listOf(outer)
        val inner = Schematic(
            title = "Внутренний слой",
            regions = listOf(Region(rect(0.0, 0.0, half, y(p.innerRows)), tone = 2)),
            dims = listOf(
                Dim("${fmtCm(y(p.innerRows))} см · ${p.innerRows} р.", 0.0, y(p.innerRows), Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенный · набор ${p.castOn} п.", 0.0, half, Axis.WIDTH),
            ),
            caption = "Подкладка без убавок: прямой «стакан». Верх набора стягивается нитью.",
        )
        return listOf(outer, inner)
    }

    private fun describe(p: BeaniePlan): List<Step> {
        val i = p.input
        val double = i.style == Style.DOUBLE
        val circ = fmtCm(p.circumferenceCm)
        val diff = p.circumferenceCm - i.headCm
        val diffText = when {
            abs(diff) < 0.5 -> "ровно по мерке"
            diff < 0 -> "на ${fmtCm(-diff)} см меньше мерки"
            else -> "на ${fmtCm(diff)} см больше мерки"
        }
        val onDpn = p.circumferenceCm < MIN_CIRC_FOR_40CM_NEEDLE
        val groups = groupsOf(i)
        val crownEnd = p.firstCrownRow + p.crownRows - 1
        return buildList {
            add(
                Step(
                    "Что получится",
                    "${i.style.title}: $circ см по окружности ($diffText, ${i.fit.hint}), глубина ${fmtCm(i.depthCm)} см. " +
                        "Всего ${rowsWord(p.totalRows)}. Набор петель считается рядом 0.",
                    listOf("gauge"),
                )
            )
            val doubleAdvice = if (double) {
                " Это верхний край внутреннего слоя: в конце его нужно будет стянуть нитью. Поэтому наберите петли " +
                    "временным способом: крючком на отдельной контрастной нитке (набор потом легко распускается, " +
                    "а петли остаются открытыми)."
            } else {
                ""
            }
            add(
                if (onDpn) {
                    val per = splitEvenly(p.castOn, 4).joinToString(" + ")
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.castOn)} и распределите на 4 чулочные спицы ($per). " +
                            "Соедините в круг, не перекручивая набор. Место соединения отметьте маркером — " +
                            "здесь начинается каждый ряд.$doubleAdvice",
                        listOf("cast_on", "dpn", "join_round", "marker"),
                    )
                } else {
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.castOn)} на круговые спицы длиной 40 см и соедините в круг, " +
                            "не перекручивая набор. Место соединения отметьте маркером — здесь начинается " +
                            "каждый ряд.$doubleAdvice",
                        listOf("cast_on", "circular", "join_round", "marker"),
                    )
                }
            )
            if (double) {
                add(
                    Step(
                        "Внутренний слой",
                        "Ряды 1–${p.innerRows}: все петли лицевыми (гладь), всего ${rowsWord(p.innerRows)}. " +
                            "Слой на 1 см ниже наружного, чтобы подкладка не тянула шапку.",
                        listOf("stockinette", "knit"),
                    )
                )
                add(
                    Step(
                        "Линия сгиба",
                        "Ряд ${p.foldRow}: все петли изнаночными. Эта линия станет нижним краем шапки: " +
                            "по ней слои складываются.",
                        listOf("purl", "beanie_fold"),
                    )
                )
            }
            val bandTo = p.firstBandRow + p.bandRows - 1
            add(
                Step(
                    if (double) "Резинка наружного слоя" else "Резинка по низу",
                    "Ряды ${p.firstBandRow}–$bandTo: резинка ${i.rib.title}, всего ${rowsWord(p.bandRows)} " +
                        "(около ${fmtCm(i.gauge.cmOfRows(p.bandRows))} см).",
                    listOf(i.rib.term, "knit", "purl"),
                )
            )
            if (p.bodyRows > 0) {
                add(
                    Step(
                        "Основная часть",
                        "Ряды ${bandTo + 1}–${p.firstCrownRow - 1}: все петли лицевыми (гладь), " +
                            "всего ${rowsWord(p.bodyRows)} (около ${fmtCm(i.gauge.cmOfRows(p.bodyRows))} см).",
                        listOf("stockinette", "knit"),
                    )
                )
            }
            val rangeText = "Ряды ${p.firstCrownRow}–$crownEnd, всего ${rowsWord(p.crownRows)} — по таблице ниже."
            val dpnHint = if (onDpn) "" else " Когда петли перестанут доставать до концов лески, переложите их на чулочные спицы."
            when (i.top) {
                Top.WEDGES -> {
                    add(
                        Step(
                            "Разметка клиньев",
                            "Разделите петли на $groups ${plural(groups, "клин", "клина", "клиньев")} по " +
                                "${stitchesWord(p.groupStitches)}: маркер через каждые ${p.groupStitches} " +
                                "${plural(p.groupStitches, "петлю", "петли", "петель")}.",
                            listOf("wedge", "marker"),
                        )
                    )
                    val rhythm = when {
                        p.spaced == p.groupStitches - 2 -> "Убавляйте через ряд."
                        p.spaced == 0 -> "Убавляйте в каждом ряду."
                        else -> "Первые ${p.spaced} убавок — через ряд, остальные — в каждом ряду."
                    }
                    add(
                        Step(
                            "Макушка",
                            "$rangeText В ряду с убавками перед каждым маркером провяжите две петли вместе лицевой " +
                                "(за ряд уходит ${stitchesWord(groups)}). $rhythm$dpnHint",
                            listOf("k2tog", "dpn"),
                        )
                    )
                }
                Top.STAR -> add(
                    Step(
                        "Макушка «звёздочкой»",
                        "Разметьте 6 лучей маркерами через каждые ${p.groupStitches} " +
                            "${plural(p.groupStitches, "петлю", "петли", "петель")}. $rangeText В каждом ряду перед " +
                            "каждым маркером провяжите две петли вместе лицевой: за ряд уходит 6 петель, " +
                            "на макушке получится звезда из 6 лучей.$dpnHint",
                        listOf("beanie_star", "k2tog", "marker", "dpn"),
                    )
                )
                Top.CINCH -> {
                    val a = p.crown[0].left
                    val b = p.crown[2].left
                    add(
                        Step(
                            "Быстрая макушка",
                            "$rangeText Ряд ${p.firstCrownRow}: весь круг по две петли вместе — было ${p.castOn}, " +
                                "стало $a. Ряд ${p.firstCrownRow + 1}: все петли лицевыми. Ряд ${p.firstCrownRow + 2}: " +
                                "снова по две вместе — стало $b. Ряд ${p.firstCrownRow + 3}: ещё раз — стало ${p.finalStitches}.$dpnHint",
                            listOf("beanie_cinch", "k2tog", "dpn"),
                        )
                    )
                }
            }
            add(
                Step(
                    "Завершение",
                    "На спицах останется ${stitchesWord(p.finalStitches)}. Стяните их нитью и закрепите на изнанке.",
                    listOf("gather"),
                )
            )
            if (double) {
                add(
                    Step(
                        "Закрыть подкладку",
                        "1. Сложите шапку по линии сгиба: внутренний слой окажется внутри наружного. " +
                            "2. Распустите временный набор и снимите все открытые петли верхнего края подкладки на спицу или нить. " +
                            "3. Вденьте нить в иглу, пропустите её через все эти петли по порядку. " +
                            "4. Затяните, как макушку, и закрепите нить на изнанке.",
                        listOf("gather", "beanie_fold"),
                    )
                )
            }
            add(
                Step(
                    "Отделка",
                    "Спрячьте кончики нитей и проведите влажно-тепловую обработку. Шапка готова.",
                    listOf("ends", "blocking"),
                )
            )
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val BEANIE_TERMS: List<Term> = listOf(
    Term(
        "beanie_fold", "Линия сгиба",
        "Один круг изнаночных петель между двумя слоями. На лицевой стороне он даёт чёткую линию, " +
            "по которой полотно легко складывается пополам. У двойной шапки это нижний край."
    ),
    Term(
        "beanie_star", "Макушка «звёздочкой»",
        "Петли делят на 6 равных частей-лучей. В каждом ряду в конце каждого луча провязывают две петли вместе, " +
            "и макушка быстро сходится в центр. На ней видны шесть линий-лучей."
    ),
    Term(
        "beanie_cinch", "Быстрая стянутая макушка",
        "Вместо плавных убавок несколько раз подряд провязывают по две петли вместе по всему кругу: " +
            "петель каждый раз вдвое меньше. После трёх таких кругов остаётся совсем немного петель, " +
            "их стягивают нитью. Макушка выходит чуть острее, зато вяжется за четыре ряда."
    ),
)
