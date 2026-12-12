// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.crochet

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.GENERAL_ERROR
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
import io.github.bergru.petelka.engine.knit.FOOT_SIZES
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.rect
import io.github.bergru.petelka.engine.roundsWord
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

/** Посадка: на сколько обхват носка меньше мерки стопы. Крючковое полотно тянется слабо, но чуть-чуть. */
enum class SockFit(val title: String, val ease: Double) {
    SNUG("Плотно", -0.10),
    REGULAR("Обычно", -0.05),
    LOOSE("Свободно", 0.0),
}

/** Размер для пресета: мерки стопы из общей таблицы [FOOT_SIZES], высота и край носка — по размеру. */
internal data class SockSize(val size: Int, val footCm: Double, val girthCm: Double, val legCm: Double, val cuffCm: Double)

internal val CROCHET_SOCK_SIZES: List<SockSize> = FOOT_SIZES.map {
    SockSize(
        it.shoe, it.lengthCm, it.girthCm,
        legCm = when { it.shoe <= 26 -> 8.0; it.shoe <= 34 -> 12.0; else -> 16.0 },
        cuffCm = if (it.shoe <= 26) 2.0 else 3.0,
    )
}

data class CrochetSockPlan(
    val stitches: Int,
    val circumferenceCm: Double,
    /** Круги мыска: от 12 петель до обхвата, по 4 прибавки за круг. */
    val toeRows: Int,
    /** Круги стопы без прибавок после мыска, до круга с окошком. */
    val footRows: Int,
    val holeRound: Int,
    val legFirstRound: Int,
    val legPlainRows: Int,
    val cuffRows: Int,
    val lastRound: Int,
    /** Петель по кругу пятки: обхват + 2. */
    val heelStitches: Int,
    val heelRows: Int,
    val heelTipRows: Int,
    val heelFinalStitches: Int,
    /** Сколько петель в круге дала бы мерка (до округления и минимума). */
    val targetStitches: Double,
)

object CrochetSocks : Pattern {
    override val id = "crochet_socks"
    override val craft = Craft.CROCHET
    override val title = "Носки и следки крючком"
    override val hint = "От мыска, по размеру стопы"
    override val intro = "Носок вяжется по кругу сбн от мыска к паголенку. Пятка вяжется в конце, отдельно, " +
        "вокруг окошка, — так не нужно держать в голове сложные повороты. Понадобятся тонкая пряжа " +
        "для носков, крючок поменьше обычного и маркер."

    const val FOOT = "foot"
    const val GIRTH = "girth"
    const val LEG = "leg"
    const val CUFF = "cuff"
    const val FIT = "fit"

    private const val MIN_STITCHES = MIN_ROUND_STITCHES
    private const val TOE_START = 12

    override val inputs = Inputs.crochetGauge() + listOf(
        NumberInput(
            FOOT, "Мерки стопы", "Длина стопы", "см", 8.0..32.0,
            missing = "Введите длину стопы или выберите размер обуви в списке.",
            outOfRange = "Длина стопы бывает от 8 см (малыш) до 32 см.",
            hint = "Встаньте на лист бумаги и отметьте самую дальнюю точку пятки и конец большого пальца.",
        ),
        NumberInput(
            GIRTH, "Мерки стопы", "Обхват стопы", "см", 8.0..32.0,
            missing = "Введите обхват стопы.",
            outOfRange = "Обхват стопы бывает от 8 до 32 см.",
            hint = "Лента вокруг стопы в самом широком месте, там, где пальцы переходят в стопу.",
        ),
        NumberInput(
            LEG, "Высота носка", "Высота паголенка", "см", 2.0..40.0,
            missing = "Введите высоту паголенка: от окошка пятки до верхнего края, край входит.",
            outOfRange = "Высота обычно от 2 см (следки) до 40 см (гольфы).",
            hint = "От окошка пятки до верхнего края; высота края входит в эту цифру.",
        ),
        NumberInput(
            CUFF, "Высота носка", "Высота края", "см", 1.0..10.0,
            missing = "Введите высоту верхнего края.",
            outOfRange = "Край обычно от 1 до 10 см.",
            hint = "Верхний край вяжется за заднюю стенку петли — он тянется и не сползает.",
            terms = listOf("cs_blo"),
        ),
        ChoiceInput(
            FIT, "Фасон", "Как сидит", SockFit.entries.map { Option(it.name, it.title) }, SockFit.REGULAR.name,
            hint = "Носок вяжется немного уже стопы, чтобы не морщил.",
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "28", Inputs.ROWS to "30", FOOT to "24", GIRTH to "22", LEG to "14", CUFF to "3",
        FIT to SockFit.REGULAR.name,
    )

    override val presetsLabel = "Подставить размер обуви"
    override val presets = CROCHET_SOCK_SIZES.map {
        Preset(
            "${it.size} размер (стопа ${fmtCm(it.footCm)} см)",
            mapOf(FOOT to fmtCm(it.footCm), GIRTH to fmtCm(it.girthCm), LEG to fmtCm(it.legCm), CUFF to fmtCm(it.cuffCm)),
        )
    }

    internal class Calculated(val plan: CrochetSockPlan, val heel: Taper, val s: Double, val rpc: Double)

    internal fun plan(v: Values): Calc<Calculated> {
        val g = v.gauge()
        val s = g.stitchesPerCm
        val rpc = g.rowsPerCm
        val fit = SockFit.valueOf(v.choice(FIT))

        val target = v.num(GIRTH) * (1 + fit.ease) * s
        val n = maxOf(MIN_STITCHES, (target / 4).roundToInt() * 4)
        val circ = n / s
        val toeRows = (n - 8) / 4          // 12 + 4·(k−1) = n при k = (n − 8) / 4
        val heelStitches = n + 2
        val heel = Taper(heelStitches, g.rowsFor(circ / 4))
        val heelRows = 1 + heel.rows
        val heelCm = heelRows / rpc

        val before = g.rowsFor(v.num(FOOT) - heelCm)
        if (before < toeRows + 1) {
            return invalid(
                GENERAL_ERROR,
                "Стопа короче, чем мысок и пятка вместе: мысок — ${roundsWord(toeRows)} (${fmtCm(toeRows / rpc)} см), " +
                    "пятка — ${fmtCm(heelCm)} см. Увеличьте длину стопы или уменьшите обхват стопы.",
            )
        }
        val legRows = g.rowsFor(v.num(LEG))
        val cuffRows = maxOf(1, g.rowsFor(v.num(CUFF)))
        if (legRows < cuffRows) {
            return invalid(CUFF, "Край (${roundsWord(cuffRows)}) выше всего паголенка (${roundsWord(legRows)}). Уменьшите край или увеличьте высоту паголенка.")
        }
        val plan = CrochetSockPlan(
            stitches = n, circumferenceCm = circ, toeRows = toeRows, footRows = before - toeRows,
            holeRound = before + 1, legFirstRound = before + 2, legPlainRows = legRows - cuffRows,
            cuffRows = cuffRows, lastRound = before + 1 + legRows,
            heelStitches = heelStitches, heelRows = heelRows, heelTipRows = heel.rows, heelFinalStitches = heel.finalStitches,
            targetStitches = target,
        )
        return Calc.Ok(Calculated(plan, heel, s, rpc))
    }

    override fun compute(v: Values): Calc<PatternResult> = when (val c = plan(v)) {
        is Calc.Invalid -> c
        is Calc.Ok -> Calc.Ok(result(c.value))
    }

    /** Петель в каждом круге мыска: 12, 16, 20 … */
    internal fun toeStitches(p: CrochetSockPlan): List<Int> = List(p.toeRows) { TOE_START + 4 * it }

    internal fun mainRoundsOf(p: CrochetSockPlan): List<Int> =
        toeStitches(p) + List(p.lastRound - p.toeRows) { p.stitches }

    internal fun heelRoundsOf(c: Calculated): List<Int> = listOf(c.plan.heelStitches) + c.heel.rounds.map { it.after }

    internal fun result(c: Calculated): PatternResult {
        val p = c.plan
        val n = p.stitches
        val half = n / 2
        val s = c.s
        val rpc = c.rpc
        val footStart = p.toeRows + 1
        val footEnd = p.holeRound - 1
        val legEnd = p.lastRound - p.cuffRows
        val cuffStart = legEnd + 1
        val steps = buildList {
            add(
                Step(
                    "Перед началом",
                    "Свяжите образец сбн, посчитайте петли и круги в 10 см. Носок вяжется по спирали: круги " +
                        "не замыкайте, начало круга отмечайте маркером. Всего в носке ${stitchesWord(n)} по кругу.",
                    listOf("gauge", "sc", "spiral", "marker"),
                ),
            )
            add(
                Step(
                    "Мысок: ${(hfRoundsRange(1, p.toeRows))}",
                    "Свяжите 5 в. п. Круг 1: первую в. п. от крючка не вяжите, начните со 2-й. " +
                        "Сбн во 2-ю, 3-ю и 4-ю в. п. (3 сбн), 3 сбн в 5-ю (последнюю) — это один конец овала. Затем вдоль " +
                        "обратной стороны цепочки по сбн в 4-ю, 3-ю и 2-ю (3 сбн) и 3 сбн в 1-ю в. п., которую пропустили, — " +
                        "второй конец овала. Всего 12 сбн. Маркер поставьте в последнюю сбн круга 1: она на конце овала, " +
                        "то есть на боковом краю носка. Отсюда начинается каждый следующий круг. " +
                        "${hfCap(hfRoundsRange(2, p.toeRows))}: по 2 прибавки на каждом из двух концов овала (4 за круг) — " +
                        "в первую и в последнюю сбн каждой группы петель на конце, остальные петли — сбн. " +
                        "Например, круг 2: 3 сбн (бок), прибавка, сбн, прибавка (конец), 3 сбн (бок), прибавка, сбн, " +
                        "прибавка (конец) — всего 16. Каждый круг на 4 петли длиннее предыдущего: от 12 до $n, как в таблице ниже.",
                    listOf("cs_oval", "ch", "sc", "inc"),
                ),
            )
            if (p.footRows > 0) {
                add(
                    Step(
                        "Стопа: ${(hfRoundsRange(footStart, footEnd))}",
                        "${roundsWord(p.footRows)} по сбн в каждую петлю, ${stitchesWord(n)} в круге.",
                        listOf("sc"),
                    ),
                )
            }
            add(
                Step(
                    "Окошко для пятки: круг ${p.holeRound}",
                    "Это одна половина круга на пятку. Свяжите $half сбн от маркера до противоположного бокового края стопы " +
                        "(это верх стопы, эти петли остаются), затем $half в. п. и пропустите $half петель предыдущего круга " +
                        "(низ стопы, до маркера). В круге снова ${stitchesWord(n)}.",
                    listOf("cs_afterheel", "ch", "sc"),
                ),
            )
            if (p.legPlainRows > 0) {
                add(
                    Step(
                        "Паголенок: ${(hfRoundsRange(p.legFirstRound, legEnd))}",
                        "${roundsWord(p.legPlainRows)}: по сбн в каждую петлю, над окошком — в каждую воздушную петлю. " +
                            "В круге ${stitchesWord(n)}.",
                        listOf("sc"),
                    ),
                )
            }
            add(
                Step(
                    "Край: ${(hfRoundsRange(cuffStart, p.lastRound))}",
                    "${roundsWord(p.cuffRows)}: по сбн за заднюю стенку каждой петли, ${stitchesWord(n)} в круге. " +
                        "Закончите соединительным столбиком и спрячьте нить.",
                    listOf("cs_blo", "sc", "slst", "ends"),
                ),
            )
            add(
                Step(
                    "Пятка: ${roundsWord(p.heelRows)}",
                    "Вставьте крючок в угол окошка и закрепите нить. Круг 1: ${stitchesWord(p.heelStitches)} — " +
                        "1 сбн в боковой угол окошка (здесь начало круга, поставьте маркер), затем по сбн в каждую из $half " +
                        "воздушных петель цепочки (в свободные петли с обратной стороны цепочки), 1 сбн в другой боковой угол " +
                        "и по сбн в каждую из $half пропущенных петель внизу. " +
                        (if (p.heelTipRows > 0) "${hfCap(hfRoundsRange(2, p.heelRows))}: убавки в двух углах (это боковые углы, где стоят первые сбн круга 1) по таблице пятки. " else "") +
                        "Последние ${stitchesWord(p.heelFinalStitches)} стяните хвостом нити и спрячьте.",
                    listOf("cs_afterheel", "sc", "dec", "gather"),
                ),
            )
        }

        val toeTable = RowTable(
            "Мысок", "Круг 1 — 12 петель вокруг цепочки; дальше по 4 прибавки.",
            listOf("Круг", "Петель"),
            toeStitches(p).mapIndexed { i, st -> TableRow(listOf("${i + 1}", "$st"), highlight = false, row = i + 1) },
        )
        val tables = buildList {
            add(toeTable)
            if (c.heel.rows > 0) {
                add(taperTable("Пятка", "Круг 1 пятки — набор вокруг окошка. Убавки — в двух углах окошка.", c.heel, 2))
            }
        }

        val area = areaOfRounds(mainRoundsOf(p), s, rpc) + areaOfRounds(heelRoundsOf(c), s, rpc)

        val w = p.circumferenceCm / 2
        val toeCm = p.toeRows / rpc
        val holeCm = p.holeRound / rpc
        val legEndCm = legEnd / rpc
        val total = p.lastRound / rpc
        val tw = w * TOE_START / n
        val sock = Schematic(
            "Носок плашмя",
            listOf(
                Region(listOf(Pt((w - tw) / 2, 0.0), Pt((w + tw) / 2, 0.0), Pt(w, toeCm), Pt(0.0, toeCm)), tone = 2),
                Region(rect(0.0, toeCm, w, holeCm)),
                Region(rect(0.0, holeCm, w, legEndCm)),
                Region(rect(0.0, legEndCm, w, total), tone = 1),
            ),
            listOf(
                Dim("мысок ${fmtCm(toeCm)}", 0.0, toeCm, Axis.HEIGHT),
                Dim("стопа до окошка ${fmtCm(holeCm - toeCm)}", toeCm, holeCm, Axis.HEIGHT),
                Dim("паголенок ${fmtCm(legEndCm - holeCm)}", holeCm, legEndCm, Axis.HEIGHT),
                Dim("край ${fmtCm(total - legEndCm)}", legEndCm, total, Axis.HEIGHT),
                Dim("ширина ${fmtCm(w)}", 0.0, w, Axis.WIDTH),
            ),
            "Окошко для пятки — на круге ${p.holeRound}, пятка вяжется потом.",
        )
        val hw = p.heelStitches / s / 2
        val hfw = hw * p.heelFinalStitches / p.heelStitches
        val heelCm = p.heelRows / rpc
        val heelBody = (p.heelRows - p.heelTipRows) / rpc
        val heel = Schematic(
            "Пятка плашмя",
            listOf(
                Region(rect(0.0, 0.0, hw, heelBody)),
                Region(listOf(Pt(0.0, heelBody), Pt(hw, heelBody), Pt((hw + hfw) / 2, heelCm), Pt((hw - hfw) / 2, heelCm)), tone = 2),
            ),
            listOf(Dim("глубина ${fmtCm(heelCm)}", 0.0, heelCm, Axis.HEIGHT), Dim("ширина ${fmtCm(hw)}", 0.0, hw, Axis.WIDTH)),
        )
        return PatternResult(
            headline = "Свяжите 5 в. п. и начните мысок",
            summary = "${stitchesWord(n)} в круге, ${roundsWord(p.lastRound)} (${fmtCm(total)} см) и пятка из ${roundsWord(p.heelRows)}",
            steps = steps,
            schematics = listOf(sock, heel),
            tables = tables,
            fabricAreaCm2 = area,
            notes = listOfNotNull(
                "Мысок прибавляется до $n петель, дальше обхват не меняется.",
                oversizeNote(n, p.targetStitches, "носок"),
            ),
        )
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val CROCHET_SOCK_TERMS: List<Term> = listOf(
    Term(
        "cs_oval", "Овал мыска",
        "Мысок начинают не с кольца, а с короткой цепочки: вяжут по ней сбн сначала с одной стороны, " +
            "потом с другой. Получается овал. На двух концах овала добавляют петли — он растёт, " +
            "пока не станет по размеру стопы.",
    ),
    Term(
        "cs_afterheel", "Пятка-вставка",
        "Пятку не вяжут вместе с носком. На нужном круге половину петель заменяют цепочкой из воздушных " +
            "петель, носок вяжут дальше как трубу, а пятку добавляют потом: нить закрепляют по краю " +
            "окошка, вяжут по кругу и сужают в двух углах — выходит карман для пятки.",
    ),
    Term(
        "cs_blo", "Сбн за заднюю стенку петли",
        "Крючок вводят не под обе нити верхней дужки петли, а только под дальнюю от вас. Рядок получается " +
            "с гребешками и хорошо тянется поперёк — так вяжут край носка.",
    ),
)
