// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.crochet

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.GENERAL_ERROR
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
import io.github.bergru.petelka.engine.knit.HEAD_SIZES
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Столбик, которым вяжут изделие. Общий для шапки и шарфа крючком.
 * [ringStitches] — сколько столбиков в первом круге плоского круга и сколько прибавляют за круг:
 * 6 сбн, 8 пссн, 12 ссн. Так диск остаётся плоским: чем выше столбик, тем больше прибавок за круг.
 * [heightVsSc] — во сколько раз ряд этим столбиком выше ряда сбн (примерно: пссн в 1,5 раза, ссн вдвое).
 * [endsPerRow] — сколько столбиков обвязки приходится на один край ряда (для обвязки по бокам полотна).
 * [liftChains] — петли подъёма в начале ряда; у пссн и ссн в нашем описании они заменяют первый столбик.
 */
enum class HatStitch(
    val title: String,
    val abbr: String,
    val ringStitches: Int,
    val liftChains: Int,
    val liftCounts: Boolean,
    val term: String,
    val heightVsSc: Double,
    val endsPerRow: Double,
) {
    SC("Столбик без накида (сбн)", "сбн", 6, 1, false, "sc", 1.0, 1.0),
    HDC("Полустолбик с накидом (пссн)", "пссн", 8, 2, true, "hdc", 1.5, 1.5),
    DC("Столбик с накидом (ссн)", "ссн", 12, 3, true, "dc", 2.0, 2.0),
}

/**
 * Насколько шапка меньше головы по окружности. Крючковое полотно тянется хуже трикотажа,
 * поэтому запас меньше, чем у шапки на спицах (там −5…−10 %): здесь −8…0 %. Это договорённость
 * приложения, а не стандарт: хотите иначе — выберите «Свободно».
 */
enum class HatFit(val title: String, val ease: Double, val hint: String) {
    SNUG("Плотно", -0.08, "плотно облегает голову"),
    REGULAR("Обычно", -0.04, "сидит по голове, не давит"),
    LOOSE("Свободно", 0.0, "сидит свободно"),
}

/** Край шапки снизу. */
enum class HatEdge(val title: String) {
    SC_ROUNDS("Несколько кругов сбн"),
    RELIEF_RIB("Рельефная резинка"),
}

enum class HatPart { CROWN, BODY, EDGE }

data class CrochetHatInput(
    val gauge: Gauge,
    val headCm: Double,
    val depthCm: Double,
    val edgeCm: Double,
    val stitch: HatStitch = HatStitch.SC,
    val fit: HatFit = HatFit.REGULAR,
    val edge: HatEdge = HatEdge.SC_ROUNDS,
)

/** Один круг. [increases] — сколько петель прибавили к предыдущему кругу (в первом — все петли кольца). */
data class HatRound(val round: Int, val part: HatPart, val stitches: Int, val increases: Int, val text: String)

data class CrochetHatPlan(
    val input: CrochetHatInput,
    /** Кругов плоского круга (макушки): петель в последнем из них — [finalStitches]. */
    val crownRounds: Int,
    val bodyRounds: Int,
    val edgeRounds: Int,
    /** Петель в круге по окружности головы = в каждом круге после макушки. */
    val finalStitches: Int,
    val circumferenceCm: Double,
    /** Высота одного круга основным столбиком и одного круга края, см. */
    val roundCm: Double,
    val edgeRoundCm: Double,
    val rounds: List<HatRound>,
) {
    val totalRounds: Int get() = crownRounds + bodyRounds + edgeRounds
    val crownCm: Double get() = crownRounds * roundCm
    val bodyCm: Double get() = bodyRounds * roundCm
    val edgeCm: Double get() = edgeRounds * edgeRoundCm
    val totalCm: Double get() = crownCm + bodyCm + edgeCm
}

private fun roundsWord(n: Int) = "$n ${plural(n, "круг", "круга", "кругов")}"

object CrochetHat : Pattern {
    override val id = "crochet_hat"
    override val craft = Craft.CROCHET
    override val title = "Шапка крючком"
    override val hint = "От макушки вниз, плоский круг"
    override val intro = "Шапка вяжется от макушки вниз: сначала плоский круг из кольца, он растёт, пока не " +
        "дорастёт до обхвата головы, потом прямые круги до нужной глубины и край снизу. " +
        "Понадобится крючок и пряжа; шить ничего не нужно."

    const val HEAD = "head"
    const val DEPTH = "depth"
    const val EDGE_CM = "edge_cm"
    const val STITCH = "stitch"
    const val FIT = "fit"
    const val EDGE = "edge"

    override val inputs = Inputs.crochetGauge("выбранным столбиком") + listOf(
        ChoiceInput(
            STITCH, "Размер", "Каким столбиком вязать", HatStitch.entries.map { Option(it.name, it.title) }, HatStitch.SC.name,
            hint = "Сбн — плотная и тёплая шапка, пссн — быстрее и мягче, ссн — самая быстрая и ажурная. " +
                "Образец для плотности вяжите тем же столбиком.",
            terms = listOf("sc", "hdc", "dc"),
        ),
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
            hint = "От линии бровей через макушку до верха головы. Край снизу входит в эту глубину.",
        ),
        NumberInput(
            EDGE_CM, "Размер", "Высота края", "см", 1.0..10.0,
            missing = "Введите высоту края снизу.",
            outOfRange = "Край обычно от 1 до 10 см.",
        ),
        ChoiceInput(
            FIT, "Фасон", "Как сидит", HatFit.entries.map { Option(it.name, it.title) }, HatFit.REGULAR.name,
        ),
        ChoiceInput(
            EDGE, "Фасон", "Край снизу", HatEdge.entries.map { Option(it.name, it.title) }, HatEdge.SC_ROUNDS.name,
            hint = "Круги сбн — самый простой край, он держит форму. Рельефная резинка тянется и " +
                "похожа на вязаную на спицах, но нужен пссн или ссн.",
            terms = listOf("chat_relief_rib"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "16", Inputs.ROWS to "18", STITCH to HatStitch.SC.name,
        HEAD to "56", DEPTH to "21", EDGE_CM to "3", FIT to HatFit.REGULAR.name, EDGE to HatEdge.SC_ROUNDS.name,
    )

    override val presetsLabel = "Подставить размер по возрасту"

    // Мерки — средние по возрасту из HEAD_SIZES (см. комментарий там). Край берём равным «отвороту» оттуда.
    override val presets = HEAD_SIZES.map {
        Preset(
            "${it.title} — ${fmtCm(it.headCm)} см",
            mapOf(HEAD to fmtCm(it.headCm), DEPTH to fmtCm(it.depthCm), EDGE_CM to fmtCm(it.cuffCm)),
        )
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = CrochetHatInput(
            v.gauge(), v.num(HEAD), v.num(DEPTH), v.num(EDGE_CM),
            HatStitch.valueOf(v.choice(STITCH)), HatFit.valueOf(v.choice(FIT)), HatEdge.valueOf(v.choice(EDGE)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    /**
     * Расчёт. Плоский круг: круг 1 — r петель (r = [HatStitch.ringStitches]), круг n — r·n петель,
     * то есть r прибавок за круг. Число кругов k = round(мерка × (1+запас) × петель/см ÷ r),
     * петель по окружности N = k·r. Прямая часть: рядов глубины (минус край) − k.
     */
    fun plan(input: CrochetHatInput): Calc<CrochetHatPlan> {
        val g = input.gauge
        val st = input.stitch
        val r = st.ringStitches

        if (input.edge == HatEdge.RELIEF_RIB && st == HatStitch.SC) {
            return invalid(
                GENERAL_ERROR,
                "Рельефная резинка вяжется выпуклыми и вогнутыми столбиками: для этого нужен пссн или ссн. " +
                    "Выберите другой столбик или край «Несколько кругов сбн».",
            )
        }

        val wanted = input.headCm * (1 + input.fit.ease) * g.stitchesPerCm
        val k = (wanted / r).roundToInt()
        if (k < 2) {
            return invalid(
                HEAD,
                "По такой плотности на обхват головы выходит всего ${wanted.roundToInt()} петель — " +
                    "плоский круг не получится. Возьмите более тонкую пряжу или столбик пониже.",
            )
        }
        val n = k * r

        val roundCm = 1.0 / g.rowsPerCm
        // Край: круги сбн ниже основных столбиков; рельефная резинка — тем же столбиком, что и шапка.
        val edgeRoundCm = if (input.edge == HatEdge.SC_ROUNDS) roundCm / st.heightVsSc else roundCm
        val edgeRounds = maxOf(if (input.edge == HatEdge.RELIEF_RIB) 2 else 1, (input.edgeCm / edgeRoundCm).roundToInt())
        val edgeHeight = edgeRounds * edgeRoundCm
        if (edgeHeight >= input.depthCm) {
            return invalid(
                EDGE_CM,
                "Край (около ${fmtCm(edgeHeight)} см) не помещается в глубину шапки ${fmtCm(input.depthCm)} см. " +
                    "Сделайте край ниже или шапку глубже.",
            )
        }
        val body = g.rowsFor(input.depthCm - edgeHeight) - k
        if (body < 0) {
            val needCm = fmtCm(k * roundCm + edgeHeight)
            return invalid(
                DEPTH,
                "Плоский круг из ${roundsWord(k)} вместе с краем займёт около $needCm см — это больше глубины шапки. " +
                    "Увеличьте глубину или возьмите более тонкую пряжу.",
            )
        }

        val rounds = buildList {
            for (i in 1..k) add(HatRound(i, HatPart.CROWN, r * i, r, crownText(st, i)))
            for (j in 1..body) add(HatRound(k + j, HatPart.BODY, n, 0, "по 1 ${st.abbr} в каждую петлю"))
            for (j in 1..edgeRounds) {
                val text = when (input.edge) {
                    HatEdge.SC_ROUNDS -> "по 1 сбн в каждую петлю"
                    HatEdge.RELIEF_RIB -> "(выпуклый ${st.abbr}, вогнутый ${st.abbr}) × ${n / 2}"
                }
                add(HatRound(k + body + j, HatPart.EDGE, n, 0, text))
            }
        }
        return Calc.Ok(CrochetHatPlan(input, k, body, edgeRounds, n, n / g.stitchesPerCm, roundCm, edgeRoundCm, rounds))
    }

    private fun crownText(st: HatStitch, i: Int): String = when (i) {
        1 -> "${st.ringStitches} ${st.abbr} в кольцо"
        2 -> "(приб) × ${st.ringStitches}"
        else -> "(${i - 2} ${st.abbr}, приб) × ${st.ringStitches}"
    }

    fun result(p: CrochetHatPlan): PatternResult {
        val g = p.input.gauge
        val area = p.rounds.sumOf {
            val h = if (it.part == HatPart.EDGE) p.edgeRoundCm else p.roundCm
            it.stitches / g.stitchesPerCm * h
        }
        val notes = buildList {
            val want = p.input.headCm * (1 + p.input.fit.ease)
            if (abs(p.circumferenceCm - want) > 1.0) {
                add(
                    "Круг растёт сразу на ${p.input.stitch.ringStitches} петель, поэтому окружность вышла " +
                        "${fmtCm(p.circumferenceCm)} см вместо ${fmtCm(want)} см. Это нормально: чуть свободнее " +
                        "или чуть плотнее — шапка всё равно сядет по голове.",
                )
            }
            if (p.bodyRounds == 0) {
                add("Прямой части нет: макушка сразу переходит в край. Шапка выйдет неглубокой — примерьте её по ходу работы.")
            }
        }
        return PatternResult(
            headline = "Начните с кольца из ${stitchesWord(p.input.stitch.ringStitches)}",
            summary = "Всего ${roundsWord(p.totalRounds)}: плоский круг ${p.crownRounds}, прямая часть ${p.bodyRounds}, " +
                "край ${p.edgeRounds}. Последний круг макушки — ${stitchesWord(p.finalStitches)}.",
            steps = describe(p),
            schematics = listOf(schematic(p)),
            tables = listOf(roundsTable(p)),
            fabricAreaCm2 = area,
            notes = notes,
        )
    }

    private fun roundsTable(p: CrochetHatPlan) = RowTable(
        title = "Круги шапки",
        note = "Строки с прибавками выделены. «приб» — два столбика в одну петлю. " +
            "В последнем столбце — сколько петель должно быть в круге.",
        columns = listOf("Круг", "Что делать", "Петель"),
        rows = p.rounds.map {
            TableRow(listOf("${it.round}", it.text, "${it.stitches}"), highlight = it.increases > 0, row = it.round)
        },
    )

    /** Выкройка: шапка, сложенная пополам; ширина каждого круга пропорциональна числу его петель. */
    private fun schematic(p: CrochetHatPlan): Schematic {
        val half = p.circumferenceCm / 2
        // Круги снизу вверх: край, прямая часть, макушка (от последнего круга к первому).
        val bottomUp = p.rounds.reversed()
        val widths = bottomUp.map { half * it.stitches / p.finalStitches }
        val y = DoubleArray(bottomUp.size + 1)
        for (i in bottomUp.indices) y[i + 1] = y[i] + if (bottomUp[i].part == HatPart.EDGE) p.edgeRoundCm else p.roundCm
        fun w(j: Int) = when (j) {
            0 -> widths.first()
            bottomUp.size -> widths.last()
            else -> (widths[j - 1] + widths[j]) / 2
        }
        fun band(a: Int, b: Int): List<Pt> {
            val left = (a..b).map { Pt((half - w(it)) / 2, y[it]) }
            val right = (b downTo a).map { Pt((half + w(it)) / 2, y[it]) }
            return left + right
        }
        val e = p.edgeRounds
        val b = e + p.bodyRounds
        val total = bottomUp.size
        return Schematic(
            title = "Выкройка",
            regions = listOfNotNull(
                Region(band(0, e), tone = 1),
                if (p.bodyRounds > 0) Region(band(e, b), tone = 0) else null,
                Region(band(b, total), tone = 2),
            ),
            dims = listOfNotNull(
                Dim("край ${fmtCm(p.edgeCm)} см · ${p.edgeRounds} кр.", 0.0, y[e], Axis.HEIGHT),
                if (p.bodyRounds > 0) Dim("прямая часть ${fmtCm(p.bodyCm)} см · ${p.bodyRounds} кр.", y[e], y[b], Axis.HEIGHT) else null,
                Dim("макушка ${fmtCm(p.crownCm)} см · ${p.crownRounds} кр.", y[b], y[total], Axis.HEIGHT),
                Dim("${fmtCm(half)} см сложенная · ${p.finalStitches} п. по кругу", 0.0, half, Axis.WIDTH),
            ),
            caption = "Шапка сложена пополам. Контур макушки построен по числу петель в каждом круге.",
        )
    }

    private fun describe(p: CrochetHatPlan): List<Step> {
        val i = p.input
        val st = i.stitch
        val r = st.ringStitches
        val diff = p.circumferenceCm - i.headCm
        val diffText = when {
            abs(diff) < 0.5 -> "ровно по мерке"
            diff < 0 -> "на ${fmtCm(-diff)} см меньше мерки"
            else -> "на ${fmtCm(diff)} см больше мерки"
        }
        val spiral = st == HatStitch.SC
        val crownEnd = p.crownRounds
        val bodyFrom = crownEnd + 1
        val bodyTo = crownEnd + p.bodyRounds
        val edgeFrom = bodyTo + 1
        val edgeTo = p.totalRounds

        val roundMethod = if (spiral) {
            "Вяжите по спирали, не замыкая круги: после последней петли круга сразу начинайте следующий. " +
                "Положите маркер в первую петлю круга и переносите его вверх."
        } else {
            "Вяжите замкнутыми кругами. Каждый круг начинайте с ${st.liftChains} в. п. подъёма (в нашем описании " +
                "они заменяют первый ${st.abbr} круга), а заканчивайте соединительным столбиком в верхнюю петлю " +
                "подъёма. Работу не переворачивайте."
        }

        return buildList {
            add(
                Step(
                    "Что получится",
                    "Шапка по окружности ${fmtCm(p.circumferenceCm)} см ($diffText, ${i.fit.hint}), " +
                        "глубина ${fmtCm(p.totalCm)} см. Вязать будете ${st.abbr}. Всего ${roundsWord(p.totalRounds)}. " +
                        "Номер круга — для счётчика в проекте.",
                    listOf("gauge", st.term),
                )
            )
            add(
                Step(
                    "Кольцо",
                    "Круг 1: сделайте кольцо амигуруми и вяжите в него $r ${st.abbr}. $roundMethod " +
                        "Затяните кольцо за хвостик нити.",
                    buildList {
                        add("magic_ring")
                        add(st.term)
                        add(if (spiral) "spiral" else "chat_round_join")
                        if (spiral) add("marker")
                    },
                )
            )
            add(
                Step(
                    "Плоский круг (макушка)",
                    "Круги 2–$crownEnd: в каждом круге ровно $r прибавок, поэтому круг остаётся плоским и растёт " +
                        "на $r ${plural(r, "петлю", "петли", "петель")}. Формула такая: в круге n провязывают " +
                        "(n−2 ${st.abbr}, приб) и повторяют $r раз. Круг 2 — (приб) × $r, круг 3 — (1 ${st.abbr}, приб) × $r, " +
                        "круг 4 — (2 ${st.abbr}, приб) × $r и так далее. После каждого круга петель на $r больше: " +
                        "в круге $crownEnd их будет ${p.finalStitches}. Прибавки каждый круг сдвигаются на одну петлю " +
                        "вперёд — это нормально. Все круги — в таблице ниже.",
                    listOf("inc", st.term),
                )
            )
            if (p.bodyRounds > 0) {
                add(
                    Step(
                        "Прямая часть",
                        "Круги $bodyFrom–$bodyTo (${roundsWord(p.bodyRounds)}, около ${fmtCm(p.bodyCm)} см): " +
                            "прибавок больше нет, в каждую петлю вяжите по 1 ${st.abbr}. Петель в круге — " +
                            "${p.finalStitches}. Шапка пошла вниз по голове.",
                        listOf(st.term),
                    )
                )
            }
            when (i.edge) {
                HatEdge.SC_ROUNDS -> add(
                    Step(
                        "Край",
                        "Круги $edgeFrom–$edgeTo (${roundsWord(p.edgeRounds)}, около ${fmtCm(p.edgeCm)} см): " +
                            "по 1 сбн в каждую петлю, ${p.finalStitches} петель в круге. Вяжите по спирали, " +
                            "маркер переносите вверх. Сбн ниже, чем ${st.abbr}, поэтому кругов края может быть " +
                            "больше, чем кажется. Край получается плотным и держит форму.",
                        listOf("sc", "spiral", "marker"),
                    )
                )
                HatEdge.RELIEF_RIB -> add(
                    Step(
                        "Край: рельефная резинка",
                        "Круги $edgeFrom–$edgeTo (${roundsWord(p.edgeRounds)}, около ${fmtCm(p.edgeCm)} см): " +
                            "в каждом круге чередуйте выпуклый ${st.abbr} и вогнутый ${st.abbr}: " +
                            "(выпуклый, вогнутый) × ${p.finalStitches / 2}. Над выпуклым в следующем круге снова " +
                            "вяжите выпуклый, над вогнутым — вогнутый, тогда получатся вертикальные рубчики " +
                            "резинки. Подъём круга считайте первым выпуклым.",
                        listOf("chat_relief_rib", "chat_fp", "chat_bp", st.term),
                    )
                )
            }
            add(
                Step(
                    "Завершение",
                    "Закрепите нить, спрячьте кончики и по желанию отпарьте шапку. Шапка готова: " +
                        "${p.finalStitches} петель по низу, глубина около ${fmtCm(p.totalCm)} см.",
                    listOf("chat_fasten", "ends"),
                )
            )
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val CROCHET_HAT_TERMS: List<Term> = listOf(
    Term(
        "chat_round_join", "Замкнуть круг",
        "В конце круга крючок вводят в верхнюю петлю подъёма в начале этого круга и протягивают нить " +
            "сразу через неё и петлю на крючке — это соединительный столбик. Круг замкнулся, " +
            "следующий начинается снова с петель подъёма."
    ),
    Term(
        "chat_fp", "Выпуклый столбик",
        "Столбик, при котором крючок вводят не сверху в петлю, а спереди: с лицевой стороны подводят " +
            "его справа налево вокруг ножки столбика предыдущего круга и дальше вяжут как обычно. " +
            "Ножка при этом выступает на вас."
    ),
    Term(
        "chat_bp", "Вогнутый столбик",
        "Как выпуклый, но крючок подводят сзади: с изнанки вокруг ножки столбика предыдущего круга. " +
            "Ножка прячется за полотно. В паре с выпуклым получается рельефная резинка."
    ),
    Term(
        "chat_relief_rib", "Рельефная резинка крючком",
        "Выпуклые и вогнутые столбики по очереди: в каждом круге над выпуклым снова выпуклый, над вогнутым " +
            "вогнутый. Выходят вертикальные рубчики, и край тянется почти как вязаная резинка."
    ),
    Term(
        "chat_fasten", "Закрепить нить",
        "Оборвите нить, оставив хвостик 10–15 см, протяните его через последнюю петлю на крючке и " +
            "затяните. Потом хвостик спрячьте иглой в полотно."
    ),
)
