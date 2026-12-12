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

enum class ThumbMethod(val title: String) {
    GUSSET("Клин с прибавками"),
    WASTE("Прорезь на нитке"),
}

data class MittenInput(
    val gauge: Gauge,
    val palmCm: Double,
    val handCm: Double,
    val thumbCm: Double,
    val cuffCm: Double,
    val rib: Rib = Rib.RIB_2X2,
    val method: ThumbMethod = ThumbMethod.GUSSET,
)

data class MittenPlan(
    val input: MittenInput,
    val stitches: Int,
    val cuffRows: Int,
    /** Ряд, с которого начинается клин (или остаётся простая ладонь до прорези). */
    val gussetStart: Int,
    /** Прибавок по 2 петли в клине (у прорези 0). */
    val increases: Int,
    /** Через сколько рядов делать прибавку (у прорези 0). */
    val every: Int,
    /** Ряд, в котором петли пальца откладывают (клин) или вяжут нитку (прорезь). */
    val holdRow: Int,
    /** Петель большого пальца. */
    val thumbStitches: Int,
    /** Петель клина перед откладыванием (у прорези 0). */
    val gussetStitches: Int,
    /** Петель на нитке при прорези (у клина 0). */
    val wasteStitches: Int,
    val tip: TipPlan,
    val tipStart: Int,
    val totalRows: Int,
    val thumbRows: Int,
    val thumbPlain: Int,
    val thumbTip: TipPlan,
    val notes: List<String>,
) {
    val gauge: Gauge get() = input.gauge
    val circumferenceCm: Double get() = gauge.cmOfStitches(stitches)

    /** Число петель в ряду [row] (после ряда) по основному полотну: клин даёт прибавки. */
    fun stitchesAfter(row: Int): Int {
        if (input.method != ThumbMethod.GUSSET || row < gussetStart || row >= holdRow) return stitches
        val j = (row - gussetStart) / every + 1
        return stitches + 2 * minOf(j, increases)
    }
}

object Mittens : Pattern {
    override val id = "knit_mittens"
    override val craft = Craft.KNIT
    override val title = "Варежки"
    override val hint = "По кругу, большой палец клином или прорезью"
    override val intro = "Варежки вяжутся по кругу снизу вверх: резинка, ладонь с местом под большой палец, верх с убавками. " +
        "Палец вяжется отдельно. Понадобятся чулочные спицы (набор из 4–5) и нитка контрастного цвета."

    const val PALM = "palm"
    const val HAND = "hand"
    const val THUMB = "thumb"
    const val CUFF = "cuff"
    const val RIB = "rib"
    const val METHOD = "method"

    const val MIN_STITCHES = 16

    override val inputs = Inputs.knitGauge("гладью") + listOf(
        NumberInput(
            PALM, "Размер", "Обхват ладони", "см", 9.0..28.0,
            missing = "Введите обхват ладони или выберите размер в списке.",
            outOfRange = "Обхват ладони бывает от 9 см (малыш) до 28 см.",
            hint = "Ленту оберните вокруг ладони по косточкам у основания пальцев. Большой палец не захватывайте.",
        ),
        NumberInput(
            HAND, "Размер", "Длина кисти", "см", 7.0..26.0,
            missing = "Введите длину кисти или выберите размер в списке.",
            outOfRange = "Длина кисти бывает от 7 до 26 см.",
            hint = "От запястной косточки (где кончается ладонь) до кончика среднего пальца.",
        ),
        NumberInput(
            THUMB, "Размер", "Длина большого пальца", "см", 2.0..10.0,
            missing = "Введите длину большого пальца или выберите размер в списке.",
            outOfRange = "Длина большого пальца бывает от 2 до 10 см.",
            hint = "От развилки между большим и указательным пальцами до кончика.",
        ),
        NumberInput(
            CUFF, "Размер", "Высота манжеты", "см", 1.0..15.0,
            missing = "Введите высоту манжеты (резинки).",
            outOfRange = "Манжета обычно от 1 до 15 см.",
            hint = "Манжета вяжется ниже запястной косточки: она сюда не входит.",
        ),
        ChoiceInput(
            RIB, "Фасон", "Резинка манжеты", Rib.entries.map { Option(it.name, it.title) }, Rib.RIB_2X2.name,
            terms = listOf("rib1", "rib2"),
        ),
        ChoiceInput(
            METHOD, "Фасон", "Большой палец", ThumbMethod.entries.map { Option(it.name, it.title) }, ThumbMethod.GUSSET.name,
            hint = "Клин — привычный способ, палец сидит удобнее. Прорезь на нитке проще: никаких прибавок.",
            terms = listOf("thumb_gusset", "waste_yarn"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "30", PALM to "19", HAND to "18.5", THUMB to "6.5", CUFF to "6",
        RIB to Rib.RIB_2X2.name, METHOD to ThumbMethod.GUSSET.name,
    )

    override val presetsLabel = "Подставить размер по возрасту"
    override val presets = HAND_SIZES.map {
        Preset(
            "${it.title} — ладонь ${fmtCm(it.palmCm)} см",
            mapOf(
                PALM to fmtCm(it.palmCm), HAND to fmtCm(it.lengthCm), THUMB to fmtCm(it.thumbCm),
                CUFF to (if (it.palmCm < 14) "3" else if (it.palmCm < 17) "4" else "6"),
            ),
        )
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = MittenInput(
            v.gauge(), v.num(PALM), v.num(HAND), v.num(THUMB), v.num(CUFF),
            Rib.valueOf(v.choice(RIB)), ThumbMethod.valueOf(v.choice(METHOD)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: MittenInput): Calc<MittenPlan> {
        val g = input.gauge
        val spc = g.stitchesPerCm
        val notes = ArrayList<String>()
        // Варежка на 5% меньше ладони: трикотаж растянется.
        val s = roundToMultiple(input.palmCm * 0.95 * spc, 4)
        if (s < MIN_STITCHES) {
            return invalid(
                PALM,
                "При такой плотности и обхвате выходит всего ${stitchesWord(s)}: на варежку это мало. " +
                    "Возьмите более тонкую пряжу или проверьте плотность образца.",
            )
        }
        val cuffRows = maxOf(1, g.rowsFor(input.cuffCm))
        val handRows = g.rowsFor(input.handCm + 1.0) // +1 см запаса над кончиком пальца
        val total = cuffRows + handRows
        // Высота верха ≈ 0,22 окружности, но не выше 4,5 см: у больших размеров верх не должен «съедать» ладонь.
        val tip = Tips.plan(s, 8, 4, g.rowsFor(minOf(g.cmOfStitches(s) * 0.22, 4.5)))
        val tipStart = total - tip.rows + 1

        // Большой палец: окружность ≈ 0,36 обхвата ладони, чётное число петель, не меньше 8.
        val t = maxOf(8, 2 * (0.18 * input.palmCm * spc).roundToInt())
        val k = (t - 4) / 2
        val gussetStitches = t - 3
        val pre = g.rowsFor(0.12 * input.handCm)
        val gt = maxOf(2, g.rowsFor(0.28 * input.handCm))
        val gussetStart = cuffRows + pre + 1
        val gusset = input.method == ThumbMethod.GUSSET
        val every = if (gusset) (gt.toDouble() / k).roundToInt().coerceAtLeast(1) else 0
        // Клин: прибавки до верха отверстия. Прорезь: нитка проходит примерно посередине высоты будущего отверстия.
        val span = if (gusset) k * every else gt / 2
        val holdRow = gussetStart + span
        if (holdRow >= tipStart) {
            return invalid(
                HAND,
                "Для такой плотности палец не помещается: место под него кончается в ряду $holdRow, а верх начинается в ряду $tipStart. " +
                    "Проверьте длину кисти" + (if (gusset) " или выберите способ «Прорезь на нитке»." else "."),
            )
        }
        val thumbTip = Tips.plan(t, 4, 4, g.rowsFor(t / spc * 0.4))
        var thumbRows = g.rowsFor(input.thumbCm)
        if (thumbRows < thumbTip.rows + 1) {
            thumbRows = thumbTip.rows + 1
            notes += "Палец получился длиннее заданного: на одну верхушку нужно ${thumbTip.rows} р. плюс круг набора."
        }
        return Calc.Ok(
            MittenPlan(
                input, s, cuffRows, gussetStart, if (gusset) k else 0, every, holdRow, t,
                if (gusset) gussetStitches else 0, if (gusset) 0 else t / 2 - 1,
                tip, tipStart, total, thumbRows, thumbRows - thumbTip.rows, thumbTip, notes,
            )
        )
    }

    fun result(p: MittenPlan): PatternResult {
        val g = p.gauge
        val gusset = p.input.method == ThumbMethod.GUSSET
        val bodyWorked = (1 until p.tipStart).sumOf { p.stitchesAfter(it) }
        val worked = bodyWorked + p.tip.steps.sumOf { it.stitches } +
            p.thumbPlain * p.thumbStitches + p.thumbTip.steps.sumOf { it.stitches }
        val tables = buildList {
            if (gusset) {
                add(
                    RowTable(
                        "Клин большого пальца по рядам",
                        "Прибавки выделены. В ряду ${p.holdRow} петли клина откладывают на нитку.",
                        listOf("Ряд", "Что делать", "Петель"),
                        (p.gussetStart..p.holdRow).map { r ->
                            val inc = r < p.holdRow && (r - p.gussetStart) % p.every == 0
                            val text = when {
                                r == p.holdRow -> "Первые ${stitchesWord(p.gussetStitches)} после маркера — на нитку, набрать 1 петлю"
                                r == p.gussetStart -> "Сразу после маркера: прибавка, 1 петля, прибавка (+2)"
                                inc -> "Прибавка до клина и после него (+2)"
                                else -> "Все петли лицевыми"
                            }
                            val count = if (r == p.holdRow) p.stitches else p.stitchesAfter(r)
                            TableRow(listOf("$r", text, "$count"), highlight = inc || r == p.holdRow, row = r)
                        },
                    )
                )
            }
            add(Tips.table("Верх варежки по рядам", "Строки с убавками выделены. Ряды без убавок вяжутся лицевыми.", p.tip, p.tipStart))
            add(
                Tips.table(
                    "Верх пальца по кругам", "Номера кругов считаются от набора петель пальца.",
                    p.thumbTip, p.thumbPlain + 1, "Круг",
                )
            )
        }
        return PatternResult(
            headline = "Наберите ${stitchesWord(p.stitches)}",
            summary = "и провяжите ${rowsWord(p.totalRows)}: манжета ${p.cuffRows}, ладонь до верха ${p.tipStart - 1 - p.cuffRows}, " +
                "верх ${p.tip.rows}. Палец — ${stitchesWord(p.thumbStitches)}, ${rowsWord(p.thumbRows)}.",
            steps = describe(p),
            schematics = listOf(schematic(p), thumbSchematic(p)),
            tables = tables,
            fabricAreaCm2 = worked / g.stitchesPerCm / g.rowsPerCm,
            notes = p.notes,
        )
    }

    private fun schematic(p: MittenPlan): Schematic {
        val g = p.gauge
        val half = p.circumferenceCm / 2
        fun y(rows: Int) = g.cmOfRows(rows)
        val widths = listOf(p.stitches) + p.tip.steps.map { it.stitches }
        val bodyTop = p.tipStart - 1
        val left = widths.mapIndexed { i, w -> Pt((half - half * w / p.stitches) / 2, y(bodyTop + i)) }
        val right = widths.mapIndexed { i, w -> Pt((half + half * w / p.stitches) / 2, y(bodyTop + i)) }.reversed()
        return Schematic(
            title = "Выкройка варежки",
            regions = listOf(
                Region(rect(0.0, 0.0, half, y(p.cuffRows)), tone = 1),
                Region(rect(0.0, y(p.cuffRows), half, y(bodyTop)), tone = 0),
                Region(left + right, tone = 2),
            ),
            dims = listOf(
                Dim("манжета ${fmtCm(g.cmOfRows(p.cuffRows))} см · ${p.cuffRows} р.", 0.0, y(p.cuffRows), Axis.HEIGHT),
                Dim("ладонь ${bodyTop - p.cuffRows} р.", y(p.cuffRows), y(bodyTop), Axis.HEIGHT),
                Dim("верх ${fmtCm(g.cmOfRows(p.tip.rows))} см · ${p.tip.rows} р.", y(bodyTop), y(p.totalRows), Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенная · набор ${p.stitches} п.", 0.0, half, Axis.WIDTH),
            ),
            caption = "Варежка сложена пополам, место большого пальца не показано.",
        )
    }

    private fun thumbSchematic(p: MittenPlan): Schematic {
        val g = p.gauge
        val half = g.cmOfStitches(p.thumbStitches) / 2
        fun y(rows: Int) = g.cmOfRows(rows)
        val widths = listOf(p.thumbStitches) + p.thumbTip.steps.map { it.stitches }
        val left = widths.mapIndexed { i, w -> Pt((half - half * w / p.thumbStitches) / 2, y(p.thumbPlain + i)) }
        val right = widths.mapIndexed { i, w -> Pt((half + half * w / p.thumbStitches) / 2, y(p.thumbPlain + i)) }.reversed()
        return Schematic(
            title = "Большой палец",
            regions = listOf(Region(rect(0.0, 0.0, half, y(p.thumbPlain)), tone = 0), Region(left + right, tone = 2)),
            dims = listOf(
                Dim("палец ${fmtCm(y(p.thumbRows))} см · ${p.thumbRows} р.", 0.0, y(p.thumbRows), Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенный · ${p.thumbStitches} п.", 0.0, half, Axis.WIDTH),
            ),
        )
    }

    private fun describe(p: MittenPlan): List<Step> {
        val i = p.input
        val s = p.stitches
        val half = s / 2
        val gusset = i.method == ThumbMethod.GUSSET
        val gt = p.holdRow
        return buildList {
            add(
                Step(
                    "Что получится",
                    "Варежка по окружности ${fmtCm(p.circumferenceCm)} см (на ${fmtCm(i.palmCm - p.circumferenceCm)} см меньше ладони, " +
                        "она растянется), длина с манжетой ${fmtCm(p.gauge.cmOfRows(p.totalRows))} см — ${rowsWord(p.totalRows)}. " +
                        "Маркер начала круга стоит на боковом шве варежки, у края со стороны большого пальца. Первые $half петель после маркера — " +
                        "ладонь, остальные $half — тыльная сторона. Большой палец делается на боковом шве, в начале круга, " +
                        "поэтому обе варежки получаются одинаковыми: любая подходит на любую руку.",
                    listOf("gauge"),
                )
            )
            add(
                Step(
                    "Набор петель",
                    "Наберите ${stitchesWord(s)}, распределите на чулочные спицы (${splitEvenly(s, 4).joinToString(" + ")}) " +
                        "и соедините в круг, не перекручивая набор. В начале круга поставьте маркер: это боковой шов варежки.",
                    listOf("cast_on", "dpn", "join_round", "marker"),
                )
            )
            add(
                Step(
                    "Манжета",
                    "${rowRange(1, p.cuffRows)}: резинка ${i.rib.title}, всего ${rowsWord(p.cuffRows)} (около ${fmtCm(p.gauge.cmOfRows(p.cuffRows))} см).",
                    listOf(i.rib.term, "knit", "purl"),
                )
            )
            if (p.gussetStart > p.cuffRows + 1) add(
                Step(
                    "Ладонь до пальца",
                    "${rowRange(p.cuffRows + 1, p.gussetStart - 1)}: все петли лицевыми, ${rowsWord(p.gussetStart - 1 - p.cuffRows)}.",
                    listOf("stockinette"),
                )
            )
            if (gusset) {
                add(
                    Step(
                        "Клин большого пальца",
                        "${rowRange(p.gussetStart, p.holdRow - 1)}: клин всегда начинается сразу после маркера начала круга, на боковом шве. " +
                            "В круге с прибавкой: прибавка из протяжки, все петли клина лицевыми, ещё одна прибавка; остальные петли круга — лицевыми. " +
                            "В первом круге клин — 1 петля (прибавка, 1 петля, прибавка). Прибавляйте " +
                            (if (p.every == 1) "в каждом ряду" else "в каждом ${p.every}-м ряду") +
                            ", начиная с ряда ${p.gussetStart}: всего ${p.increases} ${plural(p.increases, "прибавка", "прибавки", "прибавок")}, " +
                            "клин вырастет до ${stitchesWord(p.gussetStitches)}. Остальные ряды — лицевыми. Подробно — в таблице.",
                        listOf("thumb_gusset", "m1", "marker"),
                    )
                )
                add(
                    Step(
                        "Откладываем палец",
                        "Ряд $gt: первые ${stitchesWord(p.gussetStitches)} после маркера (весь клин) снимите на нитку или булавку, " +
                            "над ними наберите 1 новую петлю и вяжите дальше. Снова ровно ${stitchesWord(s)}.",
                        listOf("holder", "cast_on"),
                    )
                )
            } else {
                add(
                    Step(
                        "Прорезь на нитке",
                        "Ряд ${p.holdRow}: сразу после маркера провяжите 1 петлю основной пряжей, потом ${stitchesWord(p.wasteStitches)} — контрастной ниткой " +
                            "(это середина высоты будущего отверстия). Верните эти петли на левую спицу и провяжите их ещё раз основной пряжей. " +
                            "Нитка останется в работе как закладка, петли не прибавляются и не убавляются.",
                        listOf("waste_yarn", "marker"),
                    )
                )
            }
            val palmEnd = p.tipStart - 1
            if (palmEnd > p.holdRow) add(
                Step(
                    "Ладонь до верха",
                    "${rowRange(p.holdRow + 1, palmEnd)}: все петли лицевыми, ${rowsWord(palmEnd - p.holdRow)}. Верх варежки начинается примерно на " +
                        "уровне кончика мизинца: примерьте и при необходимости вяжите ещё пару рядов.",
                    listOf("stockinette"),
                )
            )
            add(
                Step(
                    "Верх варежки",
                    "${rowRange(p.tipStart, p.totalRows)} (${rowsWord(p.tip.rows)}) — по таблице. Расставьте маркеры по бокам варежки: " +
                        "ладонь и тыл — по ${stitchesWord(half)}. В круге с убавками до каждого бокового маркера оставьте 3 петли: " +
                        "2 вместе лицевой, 1 лицевая; после маркера: 1 лицевая, ssk. Это 4 убавки за круг. " +
                        "Первые ${p.tip.spaced} убавок делайте через круг, остальные — в каждом круге.",
                    listOf("tip_ribbon", "k2tog", "ssk"),
                )
            )
            add(
                Step(
                    "Закрытие верха",
                    "Останется ${stitchesWord(p.tip.finalStitches)}. Разделите их на две спицы (по ${stitchesWord(p.tip.finalStitches / 2)}) " +
                        "и соедините трикотажным швом или стяните нитью.",
                    listOf("kitchener", "gather"),
                )
            )
            val pickup = if (gusset) {
                "Верните ${stitchesWord(p.gussetStitches)} с нитки на спицы и подберите ещё 3 петли по краю отверстия " +
                    "(по одной в углах и одну над набранной петлёй): всего ${p.thumbStitches}."
            } else {
                "Выньте контрастную нитку: освободятся петли с двух сторон. Наденьте на спицы ${stitchesWord(p.wasteStitches)} с одной стороны, " +
                    "${stitchesWord(p.wasteStitches + 1)} с другой и добавьте 1 петлю из угла: всего ${p.thumbStitches}."
            }
            add(
                Step(
                    "Большой палец: набор",
                    "$pickup Распределите на 3–4 спицы. Круг 1 — лицевыми; одна петля из угла может дать дырочку — закройте её нитью на изнанке.",
                    listOf("pick_up", "holder", "dpn"),
                )
            )
            if (p.thumbPlain >= 2) add(
                Step(
                    "Большой палец: длина",
                    "${rowRange(2, p.thumbPlain, "Круг", "Круги")}: все петли лицевыми (вместе с первым кругом палец — ${rowsWord(p.thumbPlain)}). " +
                        "Палец без верха вырастет до ${fmtCm(p.gauge.cmOfRows(p.thumbPlain))} см.",
                    listOf("stockinette"),
                )
            )
            add(
                Step(
                    "Большой палец: верх",
                    "${rowRange(p.thumbPlain + 1, p.thumbRows, "Круг", "Круги")} (${rowsWord(p.thumbTip.rows)}) — по таблице. Разделите петли на 4 части " +
                        "по возможности поровну (${splitEvenly(p.thumbStitches, 4).joinToString(" + ")}) и в круге с убавками провяжите " +
                        "по две последние петли каждой части вместе (k2tog). Останется ${stitchesWord(p.thumbTip.finalStitches)}: " +
                        "протяните через них нить и затяните.",
                    listOf("k2tog", "gather", "tip_ribbon"),
                )
            )
            add(Step("Отделка", "Спрячьте нити, закройте дырочки у основания пальца, отпарьте. Вторую варежку вяжите зеркально: " +
                "место клина (или прорези) переставьте на другой край ладони.", listOf("ends", "blocking")))
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val MITTEN_TERMS: List<Term> = listOf(
    Term(
        "thumb_gusset", "Клин большого пальца",
        "Треугольная вставка сбоку ладони: по обе стороны от одной петли через несколько рядов прибавляют по петле, " +
            "и ширина растёт. Когда клин достигает нужной ширины, его петли откладывают на нитку, а палец вяжут из них позже."
    ),
    Term(
        "waste_yarn", "Контрастная нитка-закладка",
        "Кусок пряжи другого цвета. Им провязывают несколько петель, потом эти же петли вяжут ещё раз основной пряжей. " +
            "Позже нитку вынимают, и на месте остаётся ровная прорезь, из которой подбирают петли для пальца."
    ),
)
