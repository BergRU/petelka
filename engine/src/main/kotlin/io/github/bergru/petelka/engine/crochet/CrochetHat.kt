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
import io.github.bergru.petelka.engine.splitEvenly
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
enum class CrochetStitch(
    val title: String,
    val abbr: String,
    val ringStitches: Int,
    val liftChains: Int,
    val liftCounts: Boolean,
    val term: String,
    val heightVsSc: Double,
    val endsPerRow: Double,
    /**
     * Ожидаемое отношение высоты ряда к ширине столбика (сбн ≈ 1, пссн ≈ 1,27, ссн ≈ 1,9): при таком
     * отношении диск с [ringStitches] прибавками за круг лежит плоско.
     */
    val expectedAspect: Double,
) {
    SC("Столбик без накида (сбн)", "сбн", 6, 1, false, "sc", 1.0, 1.0, 1.0),
    HDC("Полустолбик с накидом (пссн)", "пссн", 8, 2, true, "hdc", 1.5, 1.5, 1.27),
    DC("Столбик с накидом (ссн)", "ссн", 12, 3, true, "dc", 2.0, 2.0, 1.9);

    /**
     * Сколько в. п. цепочки основы сверх числа столбиков: подъём, который не считается столбиком,
     * целиком (сбн — 1), а у пссн и ссн — без одной в. п., заменяющей первый столбик (пссн — 1, ссн — 2).
     */
    val foundationExtra: Int get() = if (liftCounts) liftChains - 1 else liftChains
}

/**
 * Насколько шапка меньше головы по окружности. Крючковое полотно тянется хуже трикотажа,
 * поэтому запас меньше, чем у шапки на спицах (там −5…−10 %): здесь −8…0 %. Это договорённость
 * приложения, а не стандарт: хотите иначе — выберите «Свободно».
 */
enum class CrochetHatFit(val title: String, val ease: Double, val hint: String) {
    SNUG("Плотно", -0.08, "плотно облегает голову"),
    REGULAR("Обычно", -0.04, "сидит по голове, не давит"),
    LOOSE("Свободно", 0.0, "сидит свободно"),
}

/** Край шапки снизу. */
enum class CrochetHatEdge(val title: String) {
    SC_ROUNDS("Несколько кругов сбн"),
    RELIEF_RIB("Рельефная резинка"),
}

enum class CrochetHatPart { CROWN, BODY, EDGE }

data class CrochetHatInput(
    val gauge: Gauge,
    val headCm: Double,
    val depthCm: Double,
    val edgeCm: Double,
    val stitch: CrochetStitch = CrochetStitch.SC,
    val fit: CrochetHatFit = CrochetHatFit.REGULAR,
    val edge: CrochetHatEdge = CrochetHatEdge.SC_ROUNDS,
)

/** Один круг. [increases] — сколько петель прибавили к предыдущему кругу (в первом — все петли кольца). */
data class CrochetHatRound(
    val round: Int,
    val part: CrochetHatPart,
    val stitches: Int,
    val increases: Int,
    val text: String,
    /** Полный круг макушки: сколько столбиков между прибавками и со скольких петель начинается повтор. */
    val plain: Int = 0,
    val offset: Int = 0,
)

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
    val rounds: List<CrochetHatRound>,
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
            STITCH, "Размер", "Каким столбиком вязать", CrochetStitch.entries.map { Option(it.name, it.title) }, CrochetStitch.SC.name,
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
            FIT, "Фасон", "Как сидит", CrochetHatFit.entries.map { Option(it.name, it.title) }, CrochetHatFit.REGULAR.name,
        ),
        ChoiceInput(
            EDGE, "Фасон", "Край снизу", CrochetHatEdge.entries.map { Option(it.name, it.title) }, CrochetHatEdge.SC_ROUNDS.name,
            hint = "Круги сбн — самый простой край, он держит форму. Рельефная резинка тянется и " +
                "похожа на вязаную на спицах, но нужен пссн или ссн.",
            terms = listOf("chat_relief_rib"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "16", Inputs.ROWS to "18", STITCH to CrochetStitch.SC.name,
        HEAD to "56", DEPTH to "21", EDGE_CM to "3", FIT to CrochetHatFit.REGULAR.name, EDGE to CrochetHatEdge.SC_ROUNDS.name,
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
            CrochetStitch.valueOf(v.choice(STITCH)), CrochetHatFit.valueOf(v.choice(FIT)), CrochetHatEdge.valueOf(v.choice(EDGE)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    /**
     * Расчёт. Цель: N = round(мерка × (1+запас) × петель/см) петель по окружности (для резинки — чётное).
     * Плоский круг: круг 1 — r петель (r = [CrochetStitch.ringStitches]), круги 2…k−1 — полные, в них ровно
     * r прибавок, поэтому в круге j ровно r·j петель. Последний круг k = ceil(N / r) — неполный:
     * в нём m = N − r·(k−1) прибавок (1…r), разложенных по кругу как можно ровнее — окружность выходит
     * с точностью до петли. Прямая часть: рядов глубины (минус край) − k.
     */
    fun plan(input: CrochetHatInput): Calc<CrochetHatPlan> {
        val g = input.gauge
        val st = input.stitch
        val r = st.ringStitches

        if (input.edge == CrochetHatEdge.RELIEF_RIB && st == CrochetStitch.SC) {
            return invalid(
                GENERAL_ERROR,
                "Рельефная резинка вяжется выпуклыми и вогнутыми столбиками: для этого нужен пссн или ссн. " +
                    "Выберите другой столбик или край «Несколько кругов сбн».",
            )
        }

        val wanted = input.headCm * (1 + input.fit.ease) * g.stitchesPerCm
        val n = if (input.edge == CrochetHatEdge.RELIEF_RIB) 2 * (wanted / 2).roundToInt() else wanted.roundToInt()
        if (n < 2 * r) {
            return invalid(
                CrochetHat.HEAD,
                "По такой плотности на обхват головы выходит всего ${wanted.roundToInt()} петель — " +
                    "плоский круг не получится. Возьмите более тонкую пряжу или столбик пониже.",
            )
        }
        val k = (n + r - 1) / r
        val lastInc = n - r * (k - 1)

        val roundCm = 1.0 / g.rowsPerCm
        // Край: круги сбн ниже основных столбиков; рельефная резинка — тем же столбиком, что и шапка.
        val edgeRoundCm = if (input.edge == CrochetHatEdge.SC_ROUNDS) roundCm / st.heightVsSc else roundCm
        val edgeRounds = maxOf(if (input.edge == CrochetHatEdge.RELIEF_RIB) 2 else 1, (input.edgeCm / edgeRoundCm).roundToInt())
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
            var prev = 0
            for (j in 1..k) {
                val stitches = if (j < k) r * j else n
                add(crownRound(st, j, prev, stitches))
                prev = stitches
            }
            for (j in 1..body) add(CrochetHatRound(k + j, CrochetHatPart.BODY, n, 0, "по 1 ${st.abbr} в каждую петлю"))
            for (j in 1..edgeRounds) {
                val text = when (input.edge) {
                    CrochetHatEdge.SC_ROUNDS -> "по 1 сбн в каждую петлю"
                    CrochetHatEdge.RELIEF_RIB ->
                        "подъём, (вогнутый ${st.abbr}, выпуклый ${st.abbr}) × ${(n - 2) / 2}, вогнутый ${st.abbr}"
                }
                add(CrochetHatRound(k + body + j, CrochetHatPart.EDGE, n, 0, text))
            }
        }
        check(lastInc in 1..r)
        return Calc.Ok(CrochetHatPlan(input, k, body, edgeRounds, n, n / g.stitchesPerCm, roundCm, edgeRoundCm, rounds))
    }

    /**
     * Круг макушки [j] (петель было [prev], стало [stitches]). Полный круг: прибавки через m = j−2 столбиков;
     * в кругах с нечётным номером повтор начинается не с прибавки, а с o = m/2 столбиков — так прибавки соседних
     * кругов не ложатся в одну линию, а промежутки между ними в круге остаются равными. Неполный круг: прибавки
     * разложены по кругу как можно ровнее.
     */
    private fun crownRound(st: CrochetStitch, j: Int, prev: Int, stitches: Int): CrochetHatRound {
        val r = st.ringStitches
        val a = st.abbr
        val part = CrochetHatPart.CROWN
        if (j == 1) {
            val text = if (st.liftCounts) "${st.liftChains} в. п. и ${r - 1} $a в кольцо (всего $r)" else "$r $a в кольцо"
            return CrochetHatRound(1, part, stitches, r, text)
        }
        val inc = stitches - prev
        if (inc == r && prev == r * (j - 1)) {
            val m = j - 2
            val o = if (j % 2 == 1) m / 2 else 0
            val text = when {
                m == 0 -> "(приб) × $r"
                o == 0 -> "(приб, $m $a) × $r"
                else -> "$o $a, (приб, $m $a) × ${r - 1}, приб, ${m - o} $a"
            }
            return CrochetHatRound(j, part, stitches, inc, text, plain = m, offset = o)
        }
        val gaps = splitEvenly(prev - inc, inc)
        val big = gaps.first()
        val small = gaps.last()
        val nBig = gaps.count { it == big }
        fun group(g: Int) = if (g == 0) "приб" else "приб, $g $a"
        val text = if (small == big) "(${group(big)}) × $inc" else "(${group(big)}) × $nBig, (${group(small)}) × ${inc - nBig}"
        return CrochetHatRound(j, part, stitches, inc, text, plain = big)
    }

    fun result(p: CrochetHatPlan): PatternResult {
        val g = p.input.gauge
        val st = p.input.stitch
        val area = p.rounds.sumOf {
            val h = if (it.part == CrochetHatPart.EDGE) p.edgeRoundCm else p.roundCm
            it.stitches / g.stitchesPerCm * h
        }
        val notes = buildList {
            val want = p.input.headCm * (1 + p.input.fit.ease)
            if (abs(p.circumferenceCm - want) > 1.0) {
                add(
                    "Окружность вышла ${fmtCm(p.circumferenceCm)} см вместо ${fmtCm(want)} см: при такой плотности " +
                        "одна петля — это ${fmtCm(1 / g.stitchesPerCm)} см. Шапка всё равно сядет по голове.",
                )
            }
            if (p.bodyRounds == 0) {
                add("Прямой части нет: макушка сразу переходит в край. Шапка выйдет неглубокой — примерьте её по ходу работы.")
            }
            // Высота ряда к ширине столбика: насколько диск будет лежать плоско.
            val aspect = g.stitchesPer10cm / g.rowsPer10cm
            when {
                aspect > st.expectedAspect * 1.25 ->
                    add("Ряды у вас получаются выше, чем нужно для плоского круга: макушка может выгнуться чашей. Проверьте образец или вяжите потуже.")
                aspect < st.expectedAspect * 0.75 ->
                    add("Ряды у вас получаются ниже, чем нужно: край круга может пойти оборкой. Проверьте образец или вяжите свободнее.")
            }
        }
        return PatternResult(
            headline = "Начните с кольца из ${stitchesWord(st.ringStitches)}",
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
        note = "Строки с прибавками выделены. «приб» — два столбика в одну петлю; у пссн и ссн первый столбик круга — подъём. " +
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
        for (i in bottomUp.indices) y[i + 1] = y[i] + if (bottomUp[i].part == CrochetHatPart.EDGE) p.edgeRoundCm else p.roundCm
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
        val a = st.abbr
        val r = st.ringStitches
        val diff = p.circumferenceCm - i.headCm
        val diffText = when {
            abs(diff) < 0.5 -> "ровно по мерке"
            diff < 0 -> "на ${fmtCm(-diff)} см меньше мерки"
            else -> "на ${fmtCm(diff)} см больше мерки"
        }
        val spiral = st == CrochetStitch.SC
        val k = p.crownRounds
        val crown = p.rounds.filter { it.part == CrochetHatPart.CROWN }
        val last = crown.last()
        val partialLast = last.increases < r
        val fullEnd = if (partialLast) k - 1 else k
        val bodyFrom = k + 1
        val bodyTo = k + p.bodyRounds
        val edgeFrom = bodyTo + 1
        val edgeTo = p.totalRounds

        val roundMethod = if (spiral) {
            "Вяжите по спирали, не замыкая круги: после последней петли круга сразу начинайте следующий. " +
                "Положите маркер в первую петлю круга и переносите его вверх."
        } else {
            "Вяжите замкнутыми кругами. Каждый круг начинайте с ${st.liftChains} в. п. подъёма — в нашем описании " +
                "они заменяют первый $a круга, — а заканчивайте соединительным столбиком в верхнюю петлю " +
                "подъёма. Работу не переворачивайте."
        }

        return buildList {
            add(
                Step(
                    "Что получится",
                    "Шапка по окружности ${fmtCm(p.circumferenceCm)} см ($diffText, ${i.fit.hint}), " +
                        "глубина ${fmtCm(p.totalCm)} см. Вязать будете $a. Всего ${roundsWord(p.totalRounds)}. " +
                        "Номер круга — для счётчика в проекте.",
                    listOf("gauge", st.term),
                )
            )
            add(
                Step(
                    "Кольцо",
                    "Круг 1: сделайте кольцо амигуруми и вяжите в него " +
                        (if (st.liftCounts) "${st.liftChains} в. п. подъёма и ${r - 1} $a — всего $r $a с подъёмом. "
                        else "$r $a. ") +
                        "$roundMethod Затяните кольцо за хвостик нити.",
                    buildList {
                        add("magic_ring")
                        add(st.term)
                        add(if (spiral) "spiral" else "chat_round_join")
                        if (spiral) add("marker")
                    },
                )
            )
            val rules = buildList {
                if (fullEnd >= 2) {
                    add(
                        "Круги 2–$fullEnd полные: в каждом ровно $r прибавок, поэтому круг остаётся плоским и в круге n " +
                            "ровно ${r}·n петель. «Приб» — два $a в одну петлю."
                    )
                    if (!spiral) {
                        add("«Приб» в начале круга: подъём (он считается первым $a) и ещё один $a в ту же петлю.")
                    }
                    if (fullEnd >= 3) {
                        add(
                            "Между прибавками лежат n−2 столбика: круг 2 — одни прибавки, круг 3 — по 1 $a между ними, " +
                                "круг 4 — по 2 и так далее."
                        )
                    }
                    if (crown.any { it.offset > 0 }) {
                        add(
                            "В кругах с нечётным номером повтор начинается не с прибавки, а с нескольких $a " +
                                "(это видно в таблице) — так прибавки не выстраиваются в одну линию, а промежутки " +
                                "между ними остаются равными."
                        )
                    }
                }
                if (partialLast) {
                    add(
                        "Круг $k неполный: в нём только ${last.increases} ${plural(last.increases, "прибавка", "прибавки", "прибавок")} " +
                            "вместо $r, они разложены по кругу как можно ровнее — так окружность выходит по мерке. " +
                            "Строка в таблице показывает, сколько $a между прибавками."
                    )
                }
            }
            add(
                Step(
                    "Плоский круг (макушка)",
                    "Круги 2–$k: после каждого полного круга петель на $r больше; в последнем, круге $k, будет " +
                        "${p.finalStitches}. " + rules.joinToString(" ") + " Все круги — в таблице ниже.",
                    listOf("inc", st.term),
                )
            )
            if (p.bodyRounds > 0) {
                add(
                    Step(
                        "Прямая часть",
                        "Круги $bodyFrom–$bodyTo (${roundsWord(p.bodyRounds)}, около ${fmtCm(p.bodyCm)} см): " +
                            "прибавок больше нет, в каждую петлю вяжите по 1 $a. Петель в круге — " +
                            "${p.finalStitches}. Шапка пошла вниз по голове.",
                        listOf(st.term),
                    )
                )
            }
            when (i.edge) {
                CrochetHatEdge.SC_ROUNDS -> add(
                    Step(
                        "Край",
                        "Круги $edgeFrom–$edgeTo (${roundsWord(p.edgeRounds)}, около ${fmtCm(p.edgeCm)} см): " +
                            (if (spiral) ""
                            else "замкните последний круг соединительным столбиком, затем без подъёма вяжите сбн " +
                                "в первую петлю круга и сразу положите в него маркер — отсюда начинается спираль. ") +
                            "По 1 сбн в каждую петлю, ${p.finalStitches} петель в круге. Вяжите по спирали, " +
                            "маркер переносите вверх. " +
                            (if (spiral) "" else "Сбн ниже, чем $a, поэтому кругов края может быть больше, чем кажется. ") +
                            "Край получается плотным и держит форму.",
                        listOf("sc", "spiral", "marker"),
                    )
                )
                CrochetHatEdge.RELIEF_RIB -> add(
                    Step(
                        "Край: рельефная резинка",
                        "Круги $edgeFrom–$edgeTo (${roundsWord(p.edgeRounds)}, около ${fmtCm(p.edgeCm)} см): " +
                            "первый $a круга — подъём (обычный столбик), дальше чередуйте вогнутый и выпуклый $a: " +
                            "подъём, (вогнутый, выпуклый) × ${(p.finalStitches - 2) / 2}, вогнутый — " +
                            "всего ${p.finalStitches} петель. В следующем круге над вогнутым снова вяжите вогнутый, " +
                            "над выпуклым — выпуклый, тогда получатся вертикальные рубчики резинки.",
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
