// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.hat

import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.Field
import io.github.bergru.petelka.engine.Gauge
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.lcm
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.requireIn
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

/** Резинка отворота. [multiple] — кратность петель, чтобы резинка сошлась по кругу. */
enum class Rib(val title: String, val multiple: Int, val term: String) {
    RIB_1X1("1×1", 2, "rib1"),
    RIB_2X2("2×2", 4, "rib2"),
}

/**
 * Данные для шапки с отворотом. Числа приходят из полей ввода как есть (могут быть null) —
 * проверка и тексты ошибок живут здесь, а не в интерфейсе.
 */
data class CuffHatInput(
    val stitchesPer10cm: Double?,
    val rowsPer10cm: Double?,
    val headCm: Double?,
    val depthCm: Double?,
    val cuffCm: Double?,
    val fit: Fit = Fit.REGULAR,
    val rib: Rib = Rib.RIB_2X2,
    val wedges: Int = 8,
)

/** Строка порядной таблицы макушки. [perNeedle] — раскладка на 4 чулочные спицы. */
data class CrownRow(val row: Int, val decreases: Int, val stitchesLeft: Int, val perNeedle: List<Int>)

data class CuffHatPlan(
    val gauge: Gauge,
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
    val steps: List<Step>,
) {
    val cuffCm: Double get() = gauge.cmOfRows(cuffRows)
    val bodyCm: Double get() = gauge.cmOfRows(bodyRows)
    val crownCm: Double get() = gauge.cmOfRows(crownRows)
    val totalCm: Double get() = gauge.cmOfRows(totalRows)

    /** Ширина шапки в петлях после каждого ряда, от набора до последнего ряда — для рисунка выкройки. */
    fun widthProfile(): List<Int> =
        List(firstCrownRow) { castOn } + crown.map { it.stitchesLeft }
}

object CuffHat {
    val WEDGE_CHOICES = listOf(4, 6, 8)

    /** Макушка не выше этой доли глубины: иначе шапка получится «колпаком». */
    private const val MAX_CROWN_SHARE = 0.5

    /** Ниже такой окружности 40-сантиметровые круговые спицы не сойдутся — сразу чулочные. */
    private const val MIN_CIRC_FOR_40CM_NEEDLE = 46.0

    fun calculate(input: CuffHatInput): Calc<CuffHatPlan> {
        val errors = validate(input)
        if (errors.isNotEmpty()) return Calc.Invalid(errors)

        val gauge = Gauge(input.stitchesPer10cm!!, input.rowsPer10cm!!)
        val head = input.headCm!!
        val depth = input.depthCm!!
        val cuff = input.cuffCm!!
        val wedges = input.wedges

        // Окружность: мерка минус запас на растяжение, кратно и резинке, и числу клиньев.
        val multiple = lcm(input.rib.multiple, wedges)
        val castOn = roundToMultiple(head * (1 + input.fit.ease) * gauge.stitchesPerCm, multiple)
        val wedgeStitches = castOn / wedges
        if (wedgeStitches < 3) {
            return Calc.Invalid(
                mapOf(
                    Field.HEAD to "Петель слишком мало, чтобы разделить макушку на $wedges клиньев. " +
                        "Выберите меньше клиньев или более тонкую пряжу."
                )
            )
        }

        // Макушка: в каждом клине убавляем до одной петли. Сначала убавки через ряд,
        // а если макушка выходит слишком высокой — последние убавки идут в каждом ряду.
        val decreaseRounds = wedgeStitches - 1
        val depthRows = gauge.rowsFor(depth)
        val maxCrownRows = maxOf(decreaseRounds, (depthRows * MAX_CROWN_SHARE).toInt())
        val spaced = minOf(decreaseRounds - 1, maxCrownRows - decreaseRounds)
        val crownRows = decreaseRounds + spaced

        val cuffRows = maxOf(1, gauge.rowsFor(cuff))
        val totalRows = gauge.rowsFor(depth + cuff)
        val bodyRows = totalRows - cuffRows - crownRows
        if (bodyRows < 0) {
            val needCm = fmtCm(gauge.cmOfRows(cuffRows + crownRows) - cuff)
            return Calc.Invalid(
                mapOf(
                    Field.DEPTH to "Для такой окружности и плотности одна макушка займёт около $needCm см. " +
                        "Увеличьте глубину или выберите больше клиньев."
                )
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

        val draft = CuffHatPlan(
            gauge = gauge,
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
            steps = emptyList(),
        )
        return Calc.Ok(draft.copy(steps = describe(draft)))
    }

    fun validate(input: CuffHatInput): Map<Field, String> = buildMap {
        requireIn(
            Field.GAUGE_STITCHES, input.stitchesPer10cm, 5.0..60.0,
            missing = "Сколько петель в 10 см образца? Как связать образец — в подсказке выше.",
            outOfRange = "Обычно от 5 (очень толстая пряжа) до 60 (очень тонкая). Перепроверьте образец.",
        )
        requireIn(
            Field.GAUGE_ROWS, input.rowsPer10cm, 5.0..80.0,
            missing = "Сколько рядов в 10 см образца?",
            outOfRange = "Обычно от 5 до 80 рядов в 10 см. Перепроверьте образец.",
        )
        requireIn(
            Field.HEAD, input.headCm, 30.0..70.0,
            missing = "Введите обхват головы или выберите размер в списке.",
            outOfRange = "Обхват головы бывает от 30 см (младенец) до 70 см.",
        )
        requireIn(
            Field.DEPTH, input.depthCm, 8.0..35.0,
            missing = "Введите глубину шапки или выберите размер в списке.",
            outOfRange = "Глубина шапки обычно от 8 до 35 см.",
        )
        requireIn(
            Field.CUFF, input.cuffCm, 2.0..15.0,
            missing = "Введите ширину отворота.",
            outOfRange = "Отворот обычно от 2 до 15 см.",
        )
    }

    private fun describe(p: CuffHatPlan): List<Step> {
        val i = p.input
        val wedges = i.wedges
        val circ = fmtCm(p.circumferenceCm)
        val diff = p.circumferenceCm - i.headCm!!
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
                    "Шапка $circ см по окружности ($diffText, ${i.fit.hint}), глубина ${fmtCm(i.depthCm!!)} см " +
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
