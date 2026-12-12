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
import io.github.bergru.petelka.engine.Term
import io.github.bergru.petelka.engine.Values
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rect
import io.github.bergru.petelka.engine.roundToMultiple
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.splitEvenly
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

enum class HeelType(val title: String) {
    FLAP("Со стенкой"),
    BOOMERANG("Бумеранг"),
}

/** Насколько носок меньше стопы по обхвату: трикотаж тянется, и носок должен сидеть без складок. */
enum class SockFit(val title: String, val ease: Double) {
    SNUG("Плотно (−10%)", -0.10),
    SOFT("Мягче (−5%)", -0.05),
}

data class SockInput(
    val gauge: Gauge,
    val girthCm: Double,
    val footCm: Double,
    val legCm: Double,
    val cuffCm: Double,
    val fit: SockFit = SockFit.SNUG,
    val rib: Rib = Rib.RIB_2X2,
    val heel: HeelType = HeelType.FLAP,
)

/** Строка таблицы пятки. [stitches] — петель на спицах после ряда (для «бумеранга» — сколько петель в работе). */
data class HeelRow(val row: Int, val text: String, val stitches: Int, val highlight: Boolean = false)

data class SockPlan(
    val input: SockInput,
    val stitches: Int,
    val half: Int,
    val cuffRows: Int,
    val legRows: Int,
    val heelStart: Int,
    val heelRows: List<HeelRow>,
    /** Стенка: число рядов стенки (у «бумеранга» 0). */
    val flapRows: Int,
    /** Стенка: петель в середине подрезания. «Бумеранг»: петель в середине укороченных рядов. */
    val middle: Int,
    /** Стенка: боковых петель с каждой стороны. «Бумеранг»: рядов «в одну сторону». */
    val side: Int,
    /** Подбираемых петель по краю стенки с каждой стороны (у «бумеранга» 0). */
    val pickup: Int,
    /** Сколько петель убавить в клиньях после подбора (у «бумеранга» 0). */
    val gussetDecrease: Int,
    val footStart: Int,
    val footPlain: Int,
    val toeStart: Int,
    val toe: TipPlan,
    val totalRows: Int,
    val notes: List<String>,
) {
    val gauge: Gauge get() = input.gauge
    val circumferenceCm: Double get() = gauge.cmOfStitches(stitches)
    val heelRowCount: Int get() = footStart - heelStart
    /** Кругов клиньев: подбор и убавки через круг (если убавок нет, один круг подбора). */
    val gussetRounds: Int get() = if (input.heel != HeelType.FLAP) 0 else if (gussetDecrease == 0) 1 else gussetDecrease
}

object Socks : Pattern {
    override val id = "knit_socks"
    override val craft = Craft.KNIT
    override val title = "Носки"
    override val hint = "Пятка со стенкой или «бумеранг»"
    override val intro = "Носки вяжутся сверху вниз по кругу: резинка, паголенок, пятка, стопа и мысок. " +
        "Понадобятся чулочные спицы (набор из 4–5) или круговые спицы для малого диаметра."

    const val GIRTH = "girth"
    const val FOOT = "foot"
    const val LEG = "leg"
    const val CUFF = "cuff"
    const val FIT = "fit"
    const val RIB = "rib"
    const val HEEL = "heel"

    /** Меньше такого числа петель носок не получится: пятка и мысок не поместятся. */
    const val MIN_STITCHES = 16

    /** На сколько сантиметров готовый носок короче стопы. */
    const val SHORTER_CM = 0.7

    override val inputs = Inputs.knitGauge("гладью") + listOf(
        NumberInput(
            GIRTH, "Размер", "Обхват стопы", "см", 8.0..35.0,
            missing = "Введите обхват стопы или выберите размер обуви в списке.",
            outOfRange = "Обхват стопы бывает от 8 см (малыш) до 35 см.",
            hint = "Сантиметровую ленту оберните вокруг стопы в самом широком месте, у основания пальцев.",
        ),
        NumberInput(
            FOOT, "Размер", "Длина стопы", "см", 8.0..34.0,
            missing = "Введите длину стопы или выберите размер обуви в списке.",
            outOfRange = "Длина стопы бывает от 8 см (малыш) до 34 см.",
            hint = "От задней точки пятки до кончика самого длинного пальца.",
        ),
        NumberInput(
            CUFF, "Размер", "Высота резинки", "см", 1.0..15.0,
            missing = "Введите высоту резинки.",
            outOfRange = "Резинка обычно от 1 до 15 см.",
        ),
        NumberInput(
            LEG, "Размер", "Высота паголенка гладью", "см", 0.0..60.0,
            missing = "Введите высоту паголенка над пяткой (после резинки). Если нужны следки — 0.",
            outOfRange = "Высота паголенка бывает от 0 до 60 см.",
            hint = "Сколько вязать гладью после резинки до начала пятки.",
        ),
        ChoiceInput(
            FIT, "Фасон", "Как сидит", SockFit.entries.map { Option(it.name, it.title) }, SockFit.SNUG.name,
            hint = "Носок вяжут меньше стопы: трикотаж растянется и будет облегать.",
        ),
        ChoiceInput(
            RIB, "Фасон", "Резинка", Rib.entries.map { Option(it.name, it.title) }, Rib.RIB_2X2.name,
            terms = listOf("rib1", "rib2"),
        ),
        ChoiceInput(
            HEEL, "Фасон", "Пятка", HeelType.entries.map { Option(it.name, it.title) }, HeelType.FLAP.name,
            hint = "Со стенкой — плотная, держит форму, но чуть сложнее. «Бумеранг» — на укороченных рядах, без подбора петель.",
            terms = listOf("heel_flap", "boomerang"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "30", GIRTH to "22", FOOT to "24", CUFF to "4", LEG to "11",
        FIT to SockFit.SNUG.name, RIB to Rib.RIB_2X2.name, HEEL to HeelType.FLAP.name,
    )

    override val presetsLabel = "Подставить размер обуви"
    override val presets = FOOT_SIZES.map {
        Preset(
            it.title,
            mapOf(
                GIRTH to fmtCm(it.girthCm), FOOT to fmtCm(it.lengthCm),
                CUFF to (if (it.shoe <= 26) "3" else "4"), LEG to "${(it.lengthCm * 0.45).roundToInt()}",
            ),
        )
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = SockInput(
            v.gauge(), v.num(GIRTH), v.num(FOOT), v.num(LEG), v.num(CUFF),
            SockFit.valueOf(v.choice(FIT)), Rib.valueOf(v.choice(RIB)), HeelType.valueOf(v.choice(HEEL)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: SockInput): Calc<SockPlan> {
        val g = input.gauge
        val notes = ArrayList<String>()
        val s = roundToMultiple(input.girthCm * (1 + input.fit.ease) * g.stitchesPerCm, 4)
        if (s < MIN_STITCHES) {
            return invalid(
                GIRTH,
                "При такой плотности и обхвате выходит всего ${stitchesWord(s)}: на носок это мало. " +
                    "Возьмите более тонкую пряжу или проверьте плотность образца.",
            )
        }
        val f = s / 2
        val cuffRows = maxOf(1, g.rowsFor(input.cuffCm))
        val legRows = g.rowsFor(input.legCm)
        val heelStart = cuffRows + legRows + 1

        // Мысок: убавки по 4 петли до 8; высота около пятой части длины стопы, не меньше 3,5 см.
        val toe = Tips.plan(s, 8, 4, g.rowsFor(maxOf(3.5, input.footCm * 0.2)))
        val toeCm = g.cmOfRows(toe.rows)

        // Геометрия пятки со стенкой считается всегда: по ней же выравнивается длина стопы у «бумеранга».
        // Стенка: высота ≈ 0,7 ширины (чётное число рядов).
        var flapRows = maxOf(2, (g.cmOfStitches(f) * 0.7 * g.rowsPerCm / 2).roundToInt() * 2)
        val flapMiddle = maxOf(4, 2 * (f / 6.0).roundToInt())
        val flapSide = (f - flapMiddle) / 2
        // Клинья: лишних петель после подбора D = середина + ряды стенки + 2 − половина; не меньше нуля.
        val minFlap = f - flapMiddle - 2
        if (flapRows < minFlap && input.heel == HeelType.FLAP) {
            flapRows = minFlap
            notes += "Стенку пришлось сделать чуть выше ($flapRows рядов), чтобы клинья сошлись."
        } else if (flapRows < minFlap) flapRows = minFlap
        val flapGusset = flapMiddle + flapRows + 2 - f
        // Ряды пятки вдоль стопы: подрезание и клинья. Для «бумеранга» берём то же число — стопа получается одной длины.
        val refAxis = 2 * flapSide + (if (flapGusset == 0) 1 else flapGusset)

        val heelRows = ArrayList<HeelRow>()
        val middle: Int
        val side: Int
        var pickup = 0
        var gusset = 0
        val heelAxis: Int

        if (input.heel == HeelType.FLAP) {
            middle = flapMiddle
            side = flapSide
            pickup = flapRows / 2 + 1
            gusset = flapGusset
            val gussetRows = if (gusset == 0) 1 else gusset
            heelAxis = refAxis
            var row = heelStart
            for (i in 1..flapRows) {
                heelRows += HeelRow(
                    row++,
                    if (i % 2 == 1) "Лицевая сторона: *снять 1, 1 лицевая*, повторять до конца"
                    else "Изнанка: снять 1, остальные изнаночными",
                    f,
                )
            }
            for (t in 1..2 * side) {
                val text = when {
                    t == 1 -> "Лицевых ${side + middle - 1}, ssk, повернуть работу"
                    t % 2 == 1 -> "Снять 1, лицевых ${middle - 2}, ssk, повернуть"
                    else -> "Снять 1, изнаночных ${middle - 2}, 2 вместе изнаночной, повернуть"
                }
                heelRows += HeelRow(row++, text, f - t, highlight = true)
            }
            val full = s + gusset
            for (i in 1..gussetRows) {
                val dec = i % 2 == 0
                val count = full - (if (dec) i else i - 1)
                val text = when {
                    i == 1 -> "Круг с подбором: пятка, ${stitchesWord(pickup)} по краю стенки, подъём, ${stitchesWord(pickup)} по другому краю"
                    dec -> "Убавки с двух сторон подъёма (−2)"
                    else -> "Все петли лицевыми"
                }
                heelRows += HeelRow(row++, text, count, highlight = dec || i == 1)
            }
        } else {
            // Бумеранг: укороченные ряды на подошве. Середина — чётное число, подобранное так,
            // чтобы пятка занимала столько же рядов вдоль стопы, сколько пятка со стенкой.
            middle = (2 * ((f - refAxis / 2.0) / 2.0).roundToInt()).coerceIn(4, f - 2)
            side = f - middle
            heelAxis = 2 * side
            var row = heelStart
            for (j in 1..side) {
                val face = if (j % 2 == 1) "Лицевая сторона" else "Изнанка"
                heelRows += HeelRow(row++, "$face: ${stitchesWord(f - j)}, обернуть следующую, повернуть", f - j, true)
            }
            for (k in 1..side) {
                val face = if ((side + k) % 2 == 1) "Лицевая сторона" else "Изнанка"
                val tail = if (k == side) " (вся подошва)" else ", обернуть следующую, повернуть"
                heelRows += HeelRow(row++, "$face: ${stitchesWord(middle + k)}$tail, обёртки провязать вместе с петлями", middle + k, true)
            }
        }

        val heelRowCount = heelRows.size
        // Носок вяжут короче стопы: трикотаж чуть растягивается по длине и мысок должен плотно облегать пальцы.
        val footToToe = g.rowsFor(input.footCm - SHORTER_CM - toeCm)
        val footPlain = footToToe - heelAxis
        if (footPlain < 0) {
            val needCm = SHORTER_CM + toeCm + g.cmOfRows(heelAxis)
            return invalid(
                FOOT,
                "Для такой плотности пятка и мысок займут около ${fmtCm(needCm)} см, а длина стопы ${fmtCm(input.footCm)} см — " +
                    "не хватает места. Проверьте длину стопы и плотность" +
                    (if (input.heel == HeelType.FLAP) " или выберите пятку «бумеранг»." else "."),
            )
        }
        val footStart = heelStart + heelRowCount
        val toeStart = footStart + footPlain
        return Calc.Ok(
            SockPlan(
                input, s, f, cuffRows, legRows, heelStart, heelRows, flapRows, middle, side, pickup, gusset,
                footStart, footPlain, toeStart, toe, toeStart + toe.rows - 1, notes,
            )
        )
    }

    fun result(p: SockPlan): PatternResult {
        val g = p.gauge
        val flap = p.input.heel == HeelType.FLAP
        // Площадь: сумма петель, провязанных за ряд, на размер петли.
        val heelStitches = if (flap) {
            p.flapRows * p.half + (p.side + p.middle) + (2 * p.side - 1) * (p.middle + 1) +
                p.heelRows.drop(p.flapRows + 2 * p.side).sumOf { it.stitches }
        } else p.heelRows.sumOf { it.stitches }
        val worked = p.stitches * (p.cuffRows + p.legRows + p.footPlain) + heelStitches + p.toe.steps.sumOf { it.stitches }
        val tables = listOf(
            RowTable(
                if (flap) "Пятка со стенкой по рядам" else "Пятка «бумеранг» по рядам",
                "Строки подрезания и убавок выделены. «Петель» — " +
                    (if (flap) "сколько петель на спицах после ряда." else "сколько петель в работе в этом ряду."),
                listOf("Ряд", "Что делать", "Петель"),
                p.heelRows.map { TableRow(listOf("${it.row}", it.text, "${it.stitches}"), it.highlight, it.row) },
            ),
            Tips.table("Мысок по рядам", "Строки с убавками выделены. Ряды без убавок вяжутся лицевыми.", p.toe, p.toeStart),
        )
        return PatternResult(
            headline = "Наберите ${stitchesWord(p.stitches)}",
            summary = "и провяжите ${rowsWord(p.totalRows)}: резинка ${p.cuffRows}, паголенок ${p.legRows}, " +
                "пятка ${p.heelRowCount}, стопа ${p.footPlain}, мысок ${p.toe.rows}.",
            steps = describe(p),
            schematics = listOf(schematic(p)),
            tables = tables,
            fabricAreaCm2 = worked / g.stitchesPerCm / g.rowsPerCm,
            notes = p.notes,
        )
    }

    private fun schematic(p: SockPlan): Schematic {
        val g = p.gauge
        val half = p.circumferenceCm / 2
        fun y(rows: Int) = g.cmOfRows(rows)
        val cuffTop = p.cuffRows
        val legTop = cuffTop + p.legRows
        val heelTop = legTop + p.heelRowCount
        val footTop = heelTop + p.footPlain
        val total = footTop + p.toe.rows
        val toeRegion = run {
            val widths = listOf(p.stitches) + p.toe.steps.map { it.stitches }
            val left = widths.mapIndexed { i, w -> Pt((half - half * w / p.stitches) / 2, y(footTop + i)) }
            val right = widths.mapIndexed { i, w -> Pt((half + half * w / p.stitches) / 2, y(footTop + i)) }.reversed()
            Region(left + right, tone = 2)
        }
        return Schematic(
            title = "Выкройка",
            regions = listOfNotNull(
                Region(rect(0.0, 0.0, half, y(cuffTop)), tone = 1),
                if (p.legRows > 0) Region(rect(0.0, y(cuffTop), half, y(legTop)), tone = 0) else null,
                Region(rect(0.0, y(legTop), half, y(heelTop)), tone = 1),
                if (p.footPlain > 0) Region(rect(0.0, y(heelTop), half, y(footTop)), tone = 0) else null,
                toeRegion,
            ),
            dims = listOfNotNull(
                Dim("резинка ${fmtCm(g.cmOfRows(p.cuffRows))} см · ${p.cuffRows} р.", 0.0, y(cuffTop), Axis.HEIGHT),
                if (p.legRows > 0) Dim("паголенок ${fmtCm(g.cmOfRows(p.legRows))} см · ${p.legRows} р.", y(cuffTop), y(legTop), Axis.HEIGHT) else null,
                Dim("пятка ${p.heelRowCount} р.", y(legTop), y(heelTop), Axis.HEIGHT),
                if (p.footPlain > 0) Dim("стопа ${p.footPlain} р.", y(heelTop), y(footTop), Axis.HEIGHT) else null,
                Dim("мысок ${fmtCm(g.cmOfRows(p.toe.rows))} см · ${p.toe.rows} р.", y(footTop), y(total), Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенный · ${p.stitches} п.", 0.0, half, Axis.WIDTH),
            ),
            caption = "Носок, вытянутый вдоль вязания: сверху резинка, снизу мысок. Пятка нарисована прямой, " +
                "на деле она вяжется отдельными рядами по подошве.",
        )
    }

    private fun describe(p: SockPlan): List<Step> {
        val i = p.input
        val f = p.half
        val flap = i.heel == HeelType.FLAP
        val diff = i.girthCm - p.circumferenceCm
        return buildList {
            add(
                Step(
                    "Что получится",
                    "Носок по окружности ${fmtCm(p.circumferenceCm)} см (на ${fmtCm(diff)} см меньше стопы, он растянется), " +
                        "всего ${rowsWord(p.totalRows)}. Всего ${stitchesWord(p.stitches)}: первые $f от маркера — подошва, " +
                        "остальные $f — подъём. Маркер стоит на боковой стороне стопы, там, где подошва переходит в подъём. " +
                        "Готовый носок будет примерно на ${fmtCm(Socks.SHORTER_CM)} см короче стопы: трикотаж растянется.",
                    listOf("gauge"),
                )
            )
            add(
                Step(
                    "Набор петель",
                    "Наберите ${stitchesWord(p.stitches)}, распределите на чулочные спицы (${splitEvenly(p.stitches, 4).joinToString(" + ")}) " +
                        "и соедините в круг, не перекручивая набор. Поставьте маркер в начале круга: это край подошвы. " +
                        "Подошва — первые ${stitchesWord(f)} после маркера, подъём — вторые $f.",
                    listOf("cast_on", "dpn", "join_round", "marker"),
                )
            )
            add(
                Step(
                    "Резинка",
                    "${rowRange(1, p.cuffRows)}: резинка ${i.rib.title}, всего ${rowsWord(p.cuffRows)} (около ${fmtCm(p.gauge.cmOfRows(p.cuffRows))} см).",
                    listOf(i.rib.term, "knit", "purl"),
                )
            )
            if (p.legRows > 0) add(
                Step(
                    "Паголенок",
                    "${rowRange(p.cuffRows + 1, p.cuffRows + p.legRows)}: все петли лицевыми, всего ${rowsWord(p.legRows)}.",
                    listOf("stockinette", "knit"),
                )
            )
            if (flap) {
                val a = p.heelStart
                val b = a + p.flapRows - 1
                add(
                    Step(
                        "Пятка: стенка",
                        "Вяжите только подошвой (${stitchesWord(f)}), подъём отложите на спицах. ${rowRange(a, b)} (${rowsWord(p.flapRows)}) " +
                            "вяжите туда и обратно: на лицевой стороне «снять 1 петлю, 1 лицевая» до конца, на изнанке — " +
                            "«снять 1, остальные изнаночными». Так стенка получится плотной.",
                        listOf("heel_flap", "slip_stitch", "flat"),
                    )
                )
                val d = b + 2 * p.side
                add(
                    Step(
                        "Пятка: подрезание",
                        "${rowRange(b + 1, d)} (${rowsWord(2 * p.side)}): середина — ${stitchesWord(p.middle)}, по ${stitchesWord(p.side)} с краёв. " +
                            "Каждым рядом присоединяйте одну боковую петлю к середине (ssk на лицевой стороне, 2 вместе изнаночной на изнанке), " +
                            "пока боковые петли не закончатся. Останется ${stitchesWord(p.middle)}. Подробно — в таблице.",
                        listOf("heel_turn", "ssk"),
                    )
                )
                add(
                    Step(
                        "Клинья",
                        "${rowRange(d + 1, d + p.gussetRounds)}: провяжите ${stitchesWord(p.middle / 2)} пятки, переставьте маркер — это новое начало круга " +
                            "(теперь он на середине пятки). Провяжите остальные пяточные, подберите по ${stitchesWord(p.pickup)} вдоль края стенки, провяжите подъём, " +
                            "подберите столько же по другому краю и провяжите ${stitchesWord(p.middle / 2)} до маркера. " +
                            (if (p.gussetDecrease == 0) "Убавки не нужны: уже ${stitchesWord(p.stitches)}. "
                            else "Теперь петель на ${p.gussetDecrease} больше. Через круг делайте убавки с двух сторон подъёма: " +
                                "до последних 3 петель перед подъёмом, 2 вместе лицевой, 1 лицевая; подъём лицевыми; 1 лицевая, ssk, " +
                                "лицевыми до маркера. Всего ${p.gussetDecrease / 2} ${plural(p.gussetDecrease / 2, "круг", "круга", "кругов")} с убавками, в конце снова ${stitchesWord(p.stitches)}. ") +
                            "Кроме убавок, все петли лицевые.",
                        listOf("sock_gusset", "pick_up", "k2tog", "ssk"),
                    )
                )
            } else {
                val a = p.heelStart
                val b = a + 2 * p.side - 1
                add(
                    Step(
                        "Пятка «бумеранг»",
                        "Вяжите только подошвой (${stitchesWord(f)}), подъём отложите. ${rowRange(a, b)} (${rowsWord(2 * p.side)}) — укороченные. " +
                            "Сначала в каждом ряду вяжите на одну петлю меньше, пока в работе не останется ${stitchesWord(p.middle)}. " +
                            "Потом в каждом ряду на одну петлю больше, пока не провяжете всю подошву. " +
                            "Перед поворотом следующую петлю оборачивают нитью, а на обратном пути обёртку провязывают вместе с петлёй. " +
                            "Число петель в каждом ряду — в таблице. Дальше вяжите по кругу.",
                        listOf("boomerang", "short_rows", "wrap_turn"),
                    )
                )
            }
            if (p.footPlain > 0) add(
                Step(
                    "Стопа",
                    "${rowRange(p.footStart, p.toeStart - 1)}: все петли лицевыми, всего ${rowsWord(p.footPlain)} — до начала мыска " +
                        "(мысок займёт около ${fmtCm(p.gauge.cmOfRows(p.toe.rows))} см). Примеряйте: мысок должен начинаться " +
                        "там, где начинаются пальцы.",
                    listOf("stockinette"),
                )
            )
            add(
                Step(
                    "Мысок",
                    "${rowRange(p.toeStart, p.totalRows)} (${rowsWord(p.toe.rows)}) — по таблице. Расставьте маркеры по бокам стопы: " +
                        "подошва и подъём — по ${stitchesWord(f)}. В круге с убавками до каждого бокового маркера оставьте 3 петли: " +
                        "2 вместе лицевой, 1 лицевая; после маркера: 1 лицевая, ssk. Это 4 убавки за круг. " +
                        "Первые ${p.toe.spaced} убавок делайте через круг, остальные — в каждом круге.",
                    listOf("tip_ribbon", "k2tog", "ssk", "marker"),
                )
            )
            add(
                Step(
                    "Закрытие мыска",
                    "Останется ${stitchesWord(p.toe.finalStitches)}. Разделите их поровну на две спицы (по ${p.toe.finalStitches / 2}: подъём и подошва) " +
                        "и соедините трикотажным швом.",
                    listOf("kitchener", "ends"),
                )
            )
            add(Step("Отделка", "Спрячьте нити и отпарьте носок. Второй носок вяжите так же.", listOf("ends", "blocking")))
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val SOCK_TERMS: List<Term> = listOf(
    Term(
        "heel_flap", "Стенка пятки",
        "Прямоугольник, который вяжут поворотными рядами на подошвенных петлях. Каждую вторую петлю в нём снимают " +
            "не провязывая, поэтому полотно плотное и пятка не протирается."
    ),
    Term(
        "heel_turn", "Подрезание пятки",
        "Округление пятки на укороченных рядах: в каждом ряду к середине присоединяют по одной боковой петле, " +
            "пока боковые не закончатся. Получается «чашка» под пяткой."
    ),
    Term(
        "sock_gusset", "Клинья подъёма",
        "После пятки по краям стенки подбирают петли, и их становится больше обычного. Чтобы нога " +
            "не давила, лишние убавляют через круг по обе стороны подъёма, пока не вернётся прежнее число петель."
    ),
    Term(
        "boomerang", "Пятка «бумеранг»",
        "Пятка из укороченных рядов без подбора петель: сначала каждый ряд короче на одну петлю, потом " +
            "каждый ряд длиннее. Контур получается похожим на бумеранг. Число петель в носке не меняется."
    ),
    Term(
        "slip_stitch", "Снятая петля",
        "Петлю переносят с левой спицы на правую, не провязывая. На лицевых рядах нить при этом остаётся за работой, " +
            "на изнаночных — перед работой."
    ),
    Term(
        "wrap_turn", "Обёртка и поворот",
        "Следующую петлю снимают на правую спицу, нить переводят на другую сторону работы, петлю возвращают " +
            "на левую спицу и поворачивают работу. Обёртка закрывает дырочку на повороте. Позже её провязывают " +
            "вместе с петлёй, которую она обнимает."
    ),
    Term(
        "tip_ribbon", "Ленточный верх",
        "Верх носка, варежки или пальца с убавками по бокам: изделие сужается, как лента, и в конце остаётся " +
            "ровная линия петель, которую сшивают или стягивают. Сначала убавляют через круг, потом в каждом круге."
    ),
)
