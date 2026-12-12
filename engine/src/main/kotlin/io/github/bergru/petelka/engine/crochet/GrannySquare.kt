// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.crochet

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.GENERAL_ERROR
import io.github.bergru.petelka.engine.InputSpec
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.Option
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.PatternResult
import io.github.bergru.petelka.engine.Preset
import io.github.bergru.petelka.engine.Region
import io.github.bergru.petelka.engine.RowTable
import io.github.bergru.petelka.engine.Schematic
import io.github.bergru.petelka.engine.ShowIf
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.engine.Term
import io.github.bergru.petelka.engine.Values
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rect
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Один круг бабушкиного квадрата: [round] — номер, [sideGroups] — групп по 3 ссн на стороне между углами. */
data class GrannyRound(val round: Int, val sideGroups: Int, val dc: Int, val sideCm: Double)

/** Расчёт пледа из квадратов. */
data class GrannyBlanket(val cols: Int, val rows: Int, val widthCm: Double, val lengthCm: Double, val edgingStitches: Int) {
    val squares: Int get() = cols * rows
}

data class GrannyPlan(val rounds: Int, val sideCm: Double, val roundList: List<GrannyRound>, val blanket: GrannyBlanket?)

/**
 * Бабушкин квадрат. Модель (считается «как на бумаге»):
 *  - в круге N на каждой стороне N групп по 3 ссн, считая половинки углов (N-2 групп посередине и по
 *    половине угла с каждого конца), поэтому сторона после круга N = N x (сторона образца из 2 кругов / 2);
 *  - ссн в круге N = 4 угла x 6 + 4 стороны x (N-2) группы x 3 = 12 N (круг 1: тоже 12);
 *  - кругов = ближайшее целое к «нужная сторона / (образец / 2)», не меньше 2.
 * Формулы общие, тексты свои.
 */
object GrannySquare : Pattern {
    override val id = "crochet_granny"
    override val craft = Craft.CROCHET
    override val title = "Бабушкин квадрат"
    override val hint = "Квадраты и плед из них"
    override val intro = "Квадрат вяжется кругами от центра: вокруг кольца растут группы столбиков с накидом, " +
        "в каждом углу — арка из воздушных петель. Для пледа вяжут много одинаковых квадратов и соединяют. " +
        "Понадобится крючок под вашу пряжу и немного пряжи для образца из двух кругов."

    const val MODE = "mode"
    const val SIZE = "size"
    const val SAMPLE = "sample"
    const val WIDTH = "bw"
    const val LENGTH = "bl"
    const val COLORS = "colors"
    const val JOIN = "join"

    const val MODE_SQUARE = "square"
    const val MODE_BLANKET = "blanket"
    private const val MAX_ROUNDS = 40
    private const val MAX_SQUARES = 400

    /** Сколько долей квадрата можно «не доложить» до целого числа квадратов (10 %). */
    private const val SHORT_TOLERANCE = 0.1

    override val inputs: List<InputSpec> = listOf(
        ChoiceInput(
            MODE, "Что вяжем", "Что вяжем",
            listOf(Option(MODE_SQUARE, "Один квадрат"), Option(MODE_BLANKET, "Плед из квадратов")), MODE_SQUARE,
        ),
        NumberInput(
            SIZE, "Размер", "Сторона квадрата", "см", 5.0..60.0,
            missing = "Введите, какой стороны должен быть квадрат.",
            outOfRange = "Сторона квадрата — от 5 до 60 см.",
            hint = "Для пледа удобны квадраты 10–20 см.",
        ),
        NumberInput(
            SAMPLE, "Образец", "Сторона образца из 2 кругов", "см", 3.0..20.0,
            missing = "Свяжите образец из 2 кругов (подсказка ниже) и измерьте его сторону.",
            outOfRange = "Квадрат из 2 кругов обычно от 3 до 20 см. Перепроверьте замер.",
            hint = "Свяжите 2 круга квадрата той пряжей и тем крючком, которыми будете вязать. Измерьте сторону " +
                "по прямой, ничего не растягивая. Так проверяется «плотность» мотива.",
            terms = listOf("gauge", "granny_group", "granny_corner"),
        ),
        NumberInput(
            WIDTH, "Плед", "Ширина пледа", "см", 10.0..400.0,
            missing = "Введите ширину пледа.",
            outOfRange = "Ширина пледа — от 10 до 400 см.",
            showIf = ShowIf(MODE, MODE_BLANKET),
        ),
        NumberInput(
            LENGTH, "Плед", "Длина пледа", "см", 10.0..400.0,
            missing = "Введите длину пледа.",
            outOfRange = "Длина пледа — от 10 до 400 см.",
            showIf = ShowIf(MODE, MODE_BLANKET),
        ),
        ChoiceInput(
            COLORS, "Цвет и соединение", "Смена цвета",
            listOf(
                Option("one", "Один цвет"),
                Option("each", "Каждый круг — новый"),
                Option("two", "Через два круга"),
            ),
            "one", terms = listOf("granny_color"),
        ),
        ChoiceInput(
            JOIN, "Цвет и соединение", "Как соединять квадраты ",
            listOf(
                Option("slst", "Соед. столбиками"),
                Option("sc", "Столбиками без накида"),
                Option("sew", "Сшить иглой"),
            ),
            "slst", terms = listOf("granny_join"),
        ),
    )

    override val example = mapOf(
        MODE to MODE_BLANKET, SIZE to "15", SAMPLE to "5", WIDTH to "100", LENGTH to "140",
        COLORS to "each", JOIN to "slst",
    )

    override val presetsLabel = "Подставить размер"
    override val presets = listOf(
        Preset("Квадрат 15 см", mapOf(MODE to MODE_SQUARE, SIZE to "15")),
        Preset("Плед 100×140", mapOf(MODE to MODE_BLANKET, SIZE to "15", WIDTH to "100", LENGTH to "140")),
    )

    /** Круги 1..[n] по формулам из описания объекта. [halfSample] — сторона образца / 2. */
    fun rounds(n: Int, halfSample: Double): List<GrannyRound> = (1..n).map { r ->
        val groups = if (r == 1) 0 else r - 2
        GrannyRound(r, groups, 12 * r, r * halfSample)
    }

    /** Сколько кругов нужно на сторону [sizeCm] при стороне образца из 2 кругов [sampleCm]. */
    fun roundsFor(sizeCm: Double, sampleCm: Double): Int = maxOf(2, (sizeCm / (sampleCm / 2)).roundToInt())

    /** Сколько квадратов уложить на [cm] при стороне [side]: допускается недобор до 10 % квадрата. */
    fun squaresFor(cm: Double, side: Double): Int = maxOf(1, ceil(cm / side - SHORT_TOLERANCE).toInt())

    /** Петель первого круга обвязки: на сторону квадрата 4N-1 (группы и арки), по 1 на стык (2(c+r)-4 стыков), +2 на каждый из 4 углов пледа (3 сбн в одну петлю). */
    private fun edging(n: Int, cols: Int, rows: Int): Int = 2 * (cols + rows) * (4 * n - 1) + (2 * (cols + rows) - 4) + 4 * 2

    fun plan(v: Values): Calc<GrannyPlan> {
        val blanket = v.choice(MODE) == MODE_BLANKET
        val size = v.num(SIZE)
        val sample = v.num(SAMPLE)
        val n = roundsFor(size, sample)
        if (n > MAX_ROUNDS) {
            return invalid(SIZE, "Получается $n кругов — слишком много для одного квадрата. Возьмите квадрат меньше (до $MAX_ROUNDS кругов) и соединяйте.")
        }
        val half = sample / 2
        val list = rounds(n, half)
        val side = n * half
        if (!blanket) return Calc.Ok(GrannyPlan(n, side, list, null))
        val w = v.num(WIDTH)
        val l = v.num(LENGTH)
        if (side > minOf(w, l) * (1 + SHORT_TOLERANCE)) {
            return invalid(GENERAL_ERROR, "Квадрат со стороной ${fmtCm(side)} см больше пледа ${fmtCm(w)}×${fmtCm(l)} см. Уменьшите квадрат или увеличьте плед.")
        }
        val cols = squaresFor(w, side)
        val rows = squaresFor(l, side)
        if (cols * rows > MAX_SQUARES) {
            return invalid(GENERAL_ERROR, "Нужно ${cols * rows} квадратов — это слишком много. Возьмите квадрат побольше или плед поменьше.")
        }
        return Calc.Ok(GrannyPlan(n, side, list, GrannyBlanket(cols, rows, cols * side, rows * side, edging(n, cols, rows))))
    }

    private fun squaresWord(n: Int) = "$n ${plural(n, "квадрат", "квадрата", "квадратов")}"
    private fun roundsWord(n: Int) = "$n ${plural(n, "круг", "круга", "кругов")}"

    override fun compute(v: Values): Calc<PatternResult> {
        val plan = when (val p = plan(v)) {
            is Calc.Ok -> p.value
            is Calc.Invalid -> return p
        }
        val n = plan.rounds
        val side = plan.sideCm
        val b = plan.blanket
        val colors = v.choice(COLORS)
        val join = v.choice(JOIN)
        val sample = v.num(SAMPLE)

        val steps = mutableListOf<Step>()
        steps += Step(
            "Круг 1 — центр",
            "Свяжите кольцо из 4 воздушных петель и замкните его соединительным столбиком. В кольцо: 3 в. п. подъёма " +
                "(они считаются первым ссн), ещё 2 ссн, 2 в. п. — первый угол. Потом 3 раза: 3 ссн в кольцо, 2 в. п. " +
                "Замкните сс в 3-ю в. п. подъёма. Итого 12 ссн и 4 угла (4 арки из 2 в. п.).",
            listOf("ch", "slst", "dc", "granny_corner"),
        )
        steps += Step(
            "Круг 2 — углы",
            "Круг 1 закончен сс. Чтобы выйти к арке угла: сс в каждый из 2 следующих ссн и в арку из 2 в. п. " +
                "В эту арку: 3 в. п. подъёма (считаются первым ссн), 2 ссн, 2 в. п., 3 ссн — первый угол. Потом 1 в. п. " +
                "и в следующую арку: 3 ссн, 2 в. п., 3 ссн; снова 1 в. п. Так во все 4 угла. Замкните сс в 3-ю в. п. подъёма. " +
                "Всего 24 ссн. Здесь удобно измерить образец для расчёта.",
            listOf("granny_group", "granny_corner", "turning_ch"),
        )
        if (n == 3) {
            steps += Step(
                "Круг 3",
                "Сс по 2 ссн и в арку угла. Начните 3 в. п. подъёма в арке угла (первый ссн), 2 ссн, 2 в. п., 3 ссн — угол. " +
                    "Между углами — 1 группа из 3 ссн в арку из 1 в. п. предыдущего круга, потом 1 в. п. Так со всех четырёх " +
                    "сторон. Закончите сс в 3-ю в. п. подъёма. Всего 36 ссн (12×3).",
                listOf("granny_group", "granny_corner", "turning_ch"),
            )
        } else if (n >= 4) {
            val last = plan.roundList.last()
            steps += Step(
                "Круги 3–$n — прибавляем группы",
                "Каждый круг начинайте одинаково: сс по 2 ссн и в арку угла, 3 в. п. подъёма в арке угла (первый ссн), 2 ссн, " +
                    "2 в. п., 3 ссн — угол. Между углами — по группе из 3 ссн в каждую арку из 1 в. п. предыдущего круга и " +
                    "по 1 в. п. после каждой группы. Закончите круг сс в 3-ю в. п. подъёма. В круге 3 на стороне 1 группа, " +
                    "в круге 4 — 2, в круге $n — ${last.sideGroups}. Ссн в круге N: 12×N, в последнем — ${last.dc}.",
                listOf("granny_group", "granny_corner", "turning_ch"),
            )
        }
        steps += Step(
            "Размер квадрата",
            "После круга $n сторона квадрата примерно ${fmtCm(side)} см (образец из 2 кругов ${fmtCm(sample)} см, " +
                "каждый круг добавляет около ${fmtCm(sample / 2)} см). Если у вас вышло иначе, перемерьте образец и пересчитайте.",
            listOf("gauge"),
        )
        when (colors) {
            "each" -> steps += Step(
                "Смена цвета",
                "Каждый круг — новым цветом. Закончили круг: оборвите нить с хвостиком 10 см, новую нить присоедините " +
                    "в арку угла. Нужно до $n ${plural(n, "цвета", "цветов", "цветов")}: можно повторять несколько цветов по очереди.",
                listOf("granny_color"),
            )
            "two" -> steps += Step(
                "Смена цвета",
                "Цвет меняйте через два круга: круги 1–2 — первый цвет, 3–4 — второй и так далее. Всего цветных " +
                    "полос ${(n + 1) / 2}. Новую нить присоединяйте в арку угла.",
                listOf("granny_color"),
            )
        }
        if (b == null) {
            steps += Step(
                "Закончить",
                "Оборвите нить, протяните хвостик в последнюю петлю и спрячьте хвостики иглой. Расправьте квадрат " +
                    "и слегка увлажните, чтобы углы лежали ровно.",
                listOf("ends", "blocking"),
            )
        } else {
            steps += Step(
                "Сколько квадратов",
                "Плед ${fmtCm(b.widthCm)}×${fmtCm(b.lengthCm)} см: ${b.cols} в ширину и ${b.rows} в длину — " +
                    "всего ${squaresWord(b.squares)}. Вяжите все с одинаковой плотностью, лучше пряжей одной партии.",
            )
            val joinText = when (join) {
                "slst" -> "Сложите два квадрата лицом к лицу и скрепите соединительными столбиками через арки и группы. " +
                    "Шов получается плоским и аккуратным."
                "sc" -> "Сложите два квадрата лицом к лицу и скрепите столбиками без накида через обе стенки петель. " +
                    "Шов выходит заметным, рельефным — как рамка вокруг каждого квадрата."
                else -> "Сложите два квадрата лицом к лицу и сшейте иглой стежком «через край». " +
                    "Шов тонкий и ровный, подходит для лёгкого пледа."
            }
            steps += Step(
                "Как соединять",
                "$joinText Сначала соедините квадраты в полосы по ${b.cols}, потом полосы друг с другом: так углы совпадут. " +
                    "В углах соединяйте квадраты крест-накрест, чтобы там не было дырок.",
                listOf("granny_join", "seam"),
            )
            steps += Step(
                "Обвязка края",
                "Вокруг всего пледа вяжите 2–3 круга сбн (в углах по 3 сбн в одну петлю). В первом круге выйдет около " +
                    "${b.edgingStitches} петель (по ${4 * n - 1} на сторону квадрата — группы и арки, плюс по одной на стык и лишние в углах). " +
                    "Число ориентировочное: главное — чтобы край не стягивало и не волновало.",
                listOf("granny_edge", "sc"),
            )
        }

        val table = RowTable(
            "Круги квадрата",
            "«Групп на стороне» — групп по 3 ссн между углами. Сторона — после этого круга.",
            listOf("Круг", "Групп на стороне", "Ссн", "Сторона, см"),
            plan.roundList.map {
                TableRow(listOf("${it.round}", "${it.sideGroups}", "${it.dc}", fmtCm(it.sideCm)), highlight = it.round == n, row = it.round)
            },
        )

        val schematics = if (b == null) {
            listOf(
                Schematic(
                    "Квадрат", listOf(Region(rect(0.0, 0.0, side, side))),
                    listOf(
                        Dim("${fmtCm(side)} см · ${roundsWord(n)}", 0.0, side, Axis.WIDTH),
                        Dim("${fmtCm(side)} см", 0.0, side, Axis.HEIGHT),
                    ),
                ),
            )
        } else {
            val regions = buildList {
                for (c in 0 until b.cols) for (r in 0 until b.rows) {
                    add(Region(rect(c * side, r * side, (c + 1) * side, (r + 1) * side), tone = (c + r) % 2))
                }
            }
            listOf(
                Schematic(
                    "Плед из квадратов", regions,
                    listOf(
                        Dim("${b.cols} кв. · ${fmtCm(b.widthCm)} см", 0.0, b.widthCm, Axis.WIDTH),
                        Dim("${b.rows} кв. · ${fmtCm(b.lengthCm)} см", 0.0, b.lengthCm, Axis.HEIGHT),
                    ),
                    caption = "Квадрат ${fmtCm(side)} см, ${roundsWord(n)}.",
                ),
            )
        }

        val notes = buildList {
            if (b != null) {
                if (b.widthCm < v.num(WIDTH) - 0.5 || b.lengthCm < v.num(LENGTH) - 0.5) {
                    add("Плед выйдет чуть меньше заказанного: ${fmtCm(b.widthCm)}×${fmtCm(b.lengthCm)} см. Обвязка добавит по краям.")
                }
                if (b.widthCm > v.num(WIDTH) + side * 0.6 || b.lengthCm > v.num(LENGTH) + side * 0.6) {
                    add("Плед получится больше заказанного, чтобы уложить целые квадраты.")
                }
                add("Пряжу считайте на ${squaresWord(b.squares)} плюс обвязка.")
            }
            if (b == null && (kotlin.math.abs(side - v.num(SIZE)) > 0.5 || kotlin.math.abs(side - v.num(SIZE)) > 0.1 * v.num(SIZE))) {
                add("Круги считаются целыми (минимум 2), поэтому сторона выйдет ${fmtCm(side)} см вместо ${fmtCm(v.num(SIZE))} см.")
            }
            if (n > 20) add("Больше 20 кругов — квадрат получается тяжёлым и может провисать. Для большого пледа выгоднее много небольших квадратов.")
        }
        return Calc.Ok(
            PatternResult(
                headline = if (b == null) "Свяжите ${roundsWord(n)}" else "Свяжите ${squaresWord(b.squares)} по ${roundsWord(n)}",
                summary = if (b == null) "Квадрат ${fmtCm(side)}×${fmtCm(side)} см, последний круг — ${plan.roundList.last().dc} ссн"
                else "Квадрат ${fmtCm(side)} см · сетка ${b.cols}×${b.rows} · плед ${fmtCm(b.widthCm)}×${fmtCm(b.lengthCm)} см",
                steps = steps,
                schematics = schematics,
                tables = listOf(table),
                fabricAreaCm2 = (b?.squares ?: 1) * side * side,
                notes = notes,
            )
        )
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val GRANNY_TERMS: List<Term> = listOf(
    Term(
        "granny_group", "Группа из 3 ссн",
        "Три столбика с накидом подряд в одно место (в арку из воздушных петель или в центр кольца). Между " +
            "группами делают 1 воздушную петлю — в ней потом вяжут следующий круг."
    ),
    Term(
        "granny_corner", "Угол квадрата",
        "В углу вяжут 3 ссн, потом 2 воздушные петли, потом ещё 3 ссн — в одну и ту же арку. Две воздушные " +
            "петли дают квадрату угол: без них мотив свернулся бы в круг."
    ),
    Term(
        "granny_color", "Смена цвета в мотиве",
        "Закончили круг соединительным столбиком — оборвите нить, оставив хвостик 10 см. Новую нить " +
            "присоедините в арку угла: вденьте крючок, протяните петлю новой нити и вяжите дальше. Узел не нужен, " +
            "хвостики потом прячут иглой по краю."
    ),
    Term(
        "granny_join", "Соединение мотивов",
        "Два готовых квадрата кладут лицом к лицу и скрепляют по краю: соединительными столбиками (плоский шов), " +
            "столбиками без накида (рельефный шов) или иглой (тонкий шов). Квадраты сначала соединяют в полосы, " +
            "потом полосы друг с другом."
    ),
    Term(
        "granny_edge", "Обвязка края",
        "Несколько кругов простых столбиков вокруг готового изделия. Они выравнивают край и скрывают стыки. " +
            "В углах вяжут по 3 столбика в одну петлю, чтобы угол не стягивался."
    ),
)
