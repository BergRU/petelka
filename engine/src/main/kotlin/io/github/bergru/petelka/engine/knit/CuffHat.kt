// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.Gauge
import io.github.bergru.petelka.engine.Inputs
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.Option
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.PatternResult
import io.github.bergru.petelka.engine.Preset
import io.github.bergru.petelka.engine.Pt
import io.github.bergru.petelka.engine.Region
import io.github.bergru.petelka.engine.RowTable
import io.github.bergru.petelka.engine.Schematic
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.engine.Values
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.lcm
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.roundToMultiple
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.splitEvenly
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.abs

/** Насколько шапка меньше головы по окружности. Трикотаж тянется, поэтому шапка вяжется чуть меньше мерки. */
enum class Fit(val title: String, val ease: Double, val hint: String) {
    SNUG("Плотно", -0.10, "плотно облегает голову"),
    REGULAR("Обычно", -0.05, "сидит по голове, не давит"),
    LOOSE("Свободно", 0.0, "сидит свободно"),
}

/** Резинка. [multiple] — кратность петель, чтобы резинка сошлась по кругу. */
enum class Rib(val title: String, val multiple: Int, val term: String) {
    RIB_1X1("1×1", 2, "rib1"),
    RIB_2X2("2×2", 4, "rib2"),
}

data class CuffHatInput(
    val gauge: Gauge,
    val headCm: Double,
    val depthCm: Double,
    val cuffCm: Double,
    val fit: Fit = Fit.REGULAR,
    val rib: Rib = Rib.RIB_2X2,
    val wedges: Int = 8,
)

/** Строка порядной таблицы макушки. [perNeedle] — раскладка на 4 чулочные спицы. */
data class CrownRow(val row: Int, val decreases: Int, val stitchesLeft: Int, val perNeedle: List<Int>)

data class CuffHatPlan(
    val input: CuffHatInput,
    val castOn: Int,
    val circumferenceCm: Double,
    val cuffRows: Int,
    val bodyRows: Int,
    val crownRows: Int,
    val totalRows: Int,
    val firstCrownRow: Int,
    val wedgeStitches: Int,
    /** Сколько первых убавок делается через ряд; остальные идут в каждом ряду. */
    val spacedDecreases: Int,
    val crown: List<CrownRow>,
    val finalStitches: Int,
) {
    val gauge: Gauge get() = input.gauge
    val cuffCm: Double get() = gauge.cmOfRows(cuffRows)
    val bodyCm: Double get() = gauge.cmOfRows(bodyRows)
    val crownCm: Double get() = gauge.cmOfRows(crownRows)
    val totalCm: Double get() = gauge.cmOfRows(totalRows)

    /** Ширина шапки в петлях после каждого ряда, от набора до последнего ряда — для выкройки. */
    fun widthProfile(): List<Int> = List(firstCrownRow) { castOn } + crown.map { it.stitchesLeft }
}

object CuffHat : Pattern {
    override val id = "knit_cuff_hat"
    override val craft = Craft.KNIT
    override val title = "Шапка с отворотом"
    override val hint = "Резинка, гладь, макушка клиньями"
    override val intro = "Шапка вяжется по кругу снизу вверх: сначала отворот резинкой, потом гладь, " +
        "потом макушка с убавками. Понадобятся круговые спицы длиной 40 см и набор чулочных спиц того же номера."

    val WEDGE_CHOICES = listOf(4, 6, 8)

    /** Макушка не выше этой доли глубины: иначе шапка получится «колпаком». */
    private const val MAX_CROWN_SHARE = 0.5

    /** Ниже такой окружности 40-сантиметровые круговые спицы не сойдутся — сразу чулочные. */
    private const val MIN_CIRC_FOR_40CM_NEEDLE = 46.0

    const val HEAD = "head"
    const val DEPTH = "depth"
    const val CUFF = "cuff"
    const val FIT = "fit"
    const val RIB = "rib"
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
            hint = "От линии бровей через макушку до верха головы. Отворот сюда не входит.",
        ),
        NumberInput(
            CUFF, "Размер", "Ширина отворота", "см", 2.0..15.0,
            missing = "Введите ширину отворота.",
            outOfRange = "Отворот обычно от 2 до 15 см.",
        ),
        ChoiceInput(FIT, "Фасон", "Как сидит", Fit.entries.map { Option(it.name, it.title) }, Fit.REGULAR.name),
        ChoiceInput(
            RIB, "Фасон", "Резинка отворота", Rib.entries.map { Option(it.name, it.title) }, Rib.RIB_2X2.name,
            terms = listOf("rib1", "rib2"),
        ),
        ChoiceInput(
            WEDGES, "Фасон", "Клиньев на макушке", WEDGE_CHOICES.map { Option("$it", "$it") }, "8",
            hint = "Чем больше клиньев, тем круглее и ниже макушка. Для начала хорошо подходит 8.",
            terms = listOf("wedge"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "30", HEAD to "56", DEPTH to "21", CUFF to "6",
        FIT to Fit.REGULAR.name, RIB to Rib.RIB_2X2.name, WEDGES to "8",
    )

    override val presetsLabel = "Подставить размер по возрасту"
    override val presets = HEAD_SIZES.map {
        Preset(
            "${it.title} — ${fmtCm(it.headCm)} см",
            mapOf(HEAD to fmtCm(it.headCm), DEPTH to fmtCm(it.depthCm), CUFF to fmtCm(it.cuffCm)),
        )
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = CuffHatInput(
            v.gauge(), v.num(HEAD), v.num(DEPTH), v.num(CUFF),
            Fit.valueOf(v.choice(FIT)), Rib.valueOf(v.choice(RIB)), v.choice(WEDGES).toInt(),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: CuffHatInput): Calc<CuffHatPlan> {
        val gauge = input.gauge
        val wedges = input.wedges

        // Окружность: мерка минус запас на растяжение, кратно и резинке, и числу клиньев.
        val multiple = lcm(input.rib.multiple, wedges)
        val castOn = roundToMultiple(input.headCm * (1 + input.fit.ease) * gauge.stitchesPerCm, multiple)
        val wedgeStitches = castOn / wedges
        if (wedgeStitches < 3) {
            return invalid(
                HEAD,
                "Петель слишком мало, чтобы разделить макушку на $wedges клиньев. " +
                    "Выберите меньше клиньев или более тонкую пряжу.",
            )
        }

        // Макушка: в каждом клине убавляем до одной петли. Сначала убавки через ряд,
        // а если макушка выходит слишком высокой — последние убавки идут в каждом ряду.
        val decreaseRounds = wedgeStitches - 1
        val depthRows = gauge.rowsFor(input.depthCm)
        val maxCrownRows = maxOf(decreaseRounds, (depthRows * MAX_CROWN_SHARE).toInt())
        val spaced = minOf(decreaseRounds - 1, maxCrownRows - decreaseRounds)
        val crownRows = decreaseRounds + spaced

        val cuffRows = maxOf(1, gauge.rowsFor(input.cuffCm))
        val totalRows = gauge.rowsFor(input.depthCm + input.cuffCm)
        val bodyRows = totalRows - cuffRows - crownRows
        if (bodyRows < 0) {
            val needCm = fmtCm(gauge.cmOfRows(cuffRows + crownRows) - input.cuffCm)
            return invalid(
                DEPTH,
                "Для такой окружности и плотности одна макушка займёт около $needCm см. " +
                    "Увеличьте глубину или выберите больше клиньев.",
            )
        }

        val firstCrownRow = cuffRows + bodyRows + 1
        val crown = buildList {
            var left = castOn
            var row = firstCrownRow
            for (i in 0 until decreaseRounds) {
                left -= wedges
                add(CrownRow(row++, wedges, left, splitEvenly(left, 4)))
                if (i < spaced) add(CrownRow(row++, 0, left, splitEvenly(left, 4)))
            }
        }

        return Calc.Ok(
            CuffHatPlan(
                input = input,
                castOn = castOn,
                circumferenceCm = gauge.cmOfStitches(castOn),
                cuffRows = cuffRows,
                bodyRows = bodyRows,
                crownRows = crownRows,
                totalRows = totalRows,
                firstCrownRow = firstCrownRow,
                wedgeStitches = wedgeStitches,
                spacedDecreases = spaced,
                crown = crown,
                finalStitches = castOn - decreaseRounds * wedges,
            )
        )
    }

    fun result(p: CuffHatPlan): PatternResult = PatternResult(
        headline = "Наберите ${stitchesWord(p.castOn)}",
        summary = "и провяжите ${rowsWord(p.totalRows)}: отворот ${p.cuffRows}, гладь ${p.bodyRows}, " +
            "макушка ${p.crownRows}.",
        steps = describe(p),
        schematics = listOf(schematic(p)),
        tables = listOf(
            RowTable(
                title = "Макушка по рядам",
                note = "Строки с убавками выделены. Ряды без убавок вяжутся лицевыми.",
                columns = listOf("Ряд", "Убавить", "Петель", "На 4 спицах"),
                rows = p.crown.map {
                    TableRow(
                        listOf(
                            "${it.row}",
                            if (it.decreases > 0) "−${it.decreases}" else "—",
                            "${it.stitchesLeft}",
                            it.perNeedle.joinToString(" · "),
                        ),
                        highlight = it.decreases > 0,
                        row = it.row,
                    )
                },
            )
        ),
        // Полотно по профилю: сумма ширин всех рядов × высота ряда; отворот считаем один раз.
        fabricAreaCm2 = p.widthProfile().drop(1).sumOf { p.gauge.cmOfStitches(it) } / p.gauge.rowsPerCm,
    )

    /** Выкройка: шапка, сложенная пополам; контур макушки — по настоящим убавкам. */
    private fun schematic(p: CuffHatPlan): Schematic {
        val g = p.gauge
        val half = p.circumferenceCm / 2
        val profile = p.widthProfile()
        fun w(row: Int) = half * profile[row] / p.castOn
        fun y(row: Int) = g.cmOfRows(row)
        fun band(from: Int, to: Int): List<Pt> {
            val left = (from..to).map { r -> Pt((half - w(r)) / 2, y(r)) }
            val right = (to downTo from).map { r -> Pt((half + w(r)) / 2, y(r)) }
            return left + right
        }
        val cuffTop = p.cuffRows
        val bodyTop = p.cuffRows + p.bodyRows
        return Schematic(
            title = "Выкройка",
            regions = listOfNotNull(
                Region(band(0, cuffTop), tone = 1),
                if (p.bodyRows > 0) Region(band(cuffTop, bodyTop), tone = 0) else null,
                Region(band(bodyTop, p.totalRows), tone = 2),
            ),
            dims = listOfNotNull(
                Dim("отворот ${fmtCm(p.cuffCm)} см · ${p.cuffRows} р.", 0.0, y(cuffTop), Axis.HEIGHT),
                if (p.bodyRows > 0) Dim("гладь ${fmtCm(p.bodyCm)} см · ${p.bodyRows} р.", y(cuffTop), y(bodyTop), Axis.HEIGHT) else null,
                Dim("макушка ${fmtCm(p.crownCm)} см · ${p.crownRows} р.", y(bodyTop), y(p.totalRows), Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенная · набор ${p.castOn} п.", 0.0, half, Axis.WIDTH),
            ),
            caption = "Шапка сложена пополам. Контур макушки построен по таблице убавок.",
        )
    }

    private fun describe(p: CuffHatPlan): List<Step> {
        val i = p.input
        val wedges = i.wedges
        val circ = fmtCm(p.circumferenceCm)
        val diff = p.circumferenceCm - i.headCm
        val diffText = when {
            abs(diff) < 0.5 -> "ровно по мерке"
            diff < 0 -> "на ${fmtCm(-diff)} см меньше мерки"
            else -> "на ${fmtCm(diff)} см больше мерки"
        }
        val onDpn = p.circumferenceCm < MIN_CIRC_FOR_40CM_NEEDLE

        return buildList {
            add(
                Step(
                    "Что получится",
                    "Шапка $circ см по окружности ($diffText, ${i.fit.hint}), глубина ${fmtCm(i.depthCm)} см " +
                        "и отворот ${fmtCm(p.cuffCm)} см. Всего от набора до макушки ${fmtCm(p.totalCm)} см — " +
                        "${rowsWord(p.totalRows)}. Набор петель считается рядом 0.",
                    listOf("gauge"),
                )
            )
            add(
                if (onDpn) {
                    val per = splitEvenly(p.castOn, 4).joinToString(" + ")
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.castOn)} и распределите на 4 чулочные спицы ($per). " +
                            "Соедините в круг, не перекручивая набор. Место соединения отметьте маркером — " +
                            "здесь начинается каждый ряд.",
                        listOf("cast_on", "dpn", "join_round", "marker"),
                    )
                } else {
                    Step(
                        "Набор петель",
                        "Наберите ${stitchesWord(p.castOn)} на круговые спицы длиной 40 см и соедините в круг, " +
                            "не перекручивая набор. Место соединения отметьте маркером — здесь начинается " +
                            "каждый ряд.",
                        listOf("cast_on", "circular", "join_round", "marker"),
                    )
                }
            )
            add(
                Step(
                    "Отворот",
                    "Ряды 1–${p.cuffRows}: вяжите резинкой ${i.rib.title}, всего ${rowsWord(p.cuffRows)} " +
                        "(около ${fmtCm(p.cuffCm)} см). Потом отворот подогнёте наружу — у резинки обе стороны " +
                        "одинаковые, поэтому так и задумано.",
                    listOf(i.rib.term, "knit", "purl"),
                )
            )
            if (p.bodyRows > 0) {
                val from = p.cuffRows + 1
                val to = p.cuffRows + p.bodyRows
                add(
                    Step(
                        "Основная часть",
                        "Ряды $from–$to: вяжите лицевой гладью, то есть все петли лицевыми, " +
                            "всего ${rowsWord(p.bodyRows)} (около ${fmtCm(p.bodyCm)} см).",
                        listOf("stockinette", "knit"),
                    )
                )
            }
            add(
                Step(
                    "Разметка клиньев",
                    "Разделите петли на $wedges ${plural(wedges, "клин", "клина", "клиньев")} " +
                        "по ${stitchesWord(p.wedgeStitches)}: надевайте маркер через каждые ${p.wedgeStitches} " +
                        "${plural(p.wedgeStitches, "петлю", "петли", "петель")}. Маркер начала ряда " +
                        "сделайте другого цвета, чтобы не перепутать.",
                    listOf("wedge", "marker"),
                )
            )
            val rhythm = when {
                p.spacedDecreases == p.wedgeStitches - 2 -> "Убавляйте через ряд: ряд с убавками, ряд без убавок."
                p.spacedDecreases == 0 -> "Убавляйте в каждом ряду."
                else -> "Первые ${p.spacedDecreases} убавок делайте через ряд, остальные — в каждом ряду, " +
                    "иначе макушка выйдет слишком высокой."
            }
            val crownText = listOfNotNull(
                "Ряды ${p.firstCrownRow}–${p.totalRows}, всего ${rowsWord(p.crownRows)} " +
                    "(около ${fmtCm(p.crownCm)} см) — по таблице ниже.",
                "В ряду с убавками: провяжите лицевыми до двух последних петель перед маркером и " +
                    "провяжите их вместе лицевой; так у каждого маркера. За ряд уходит ${stitchesWord(wedges)}.",
                rhythm,
                if (onDpn) null else "Когда петли перестанут доставать до концов лески, переложите их " +
                    "на чулочные спицы.",
            ).joinToString(" ")
            add(Step("Макушка", crownText, listOf("k2tog", "dpn")))
            add(
                Step(
                    "Завершение",
                    "На спицах останется ${stitchesWord(p.finalStitches)}. Стяните их нитью и закрепите на изнанке.",
                    listOf("gather"),
                )
            )
            add(
                Step(
                    "Отделка",
                    "Спрячьте кончики нитей, проведите влажно-тепловую обработку и подогните отворот наружу. " +
                        "Шапка готова.",
                    listOf("ends", "blocking"),
                )
            )
        }
    }
}
