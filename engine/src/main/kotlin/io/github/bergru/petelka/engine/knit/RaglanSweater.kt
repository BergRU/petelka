// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Gauge
import io.github.bergru.petelka.engine.Inputs
import io.github.bergru.petelka.engine.Option
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.PatternResult
import io.github.bergru.petelka.engine.RowTable
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.engine.Term
import io.github.bergru.petelka.engine.Values
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

/*
 * Реглан сверху без швов. Схема (все числа — петли):
 *   набор N0 (чётное) = 2F + 2S + 4: спинка F, линия, рукав S, линия, перед F, линия, рукав S, линия;
 *   в каждом ряду прибавок +8 (по 2 на каждой из 4 линий): перед/спинка +2, рукав +2 (линии не растут);
 *   после k рядов прибавок: перед/спинка F+2k, рукав S+2k, всего N0 + 8k;
 *   корпус = 2(F+2k) + 2u (u — подрез под мышкой), рукав = S+2k + 2 линии + u.
 * Подбор: корпус должен дать обхват груди 2H, рукав — обхват плеча B, значит
 *   S = ((B - 2 - H) + (N0 - 4)/2) / 2,  F = (N0 - 4)/2 - S,  k = round((H - F - u0)/2),  u = H - F - 2k,
 * где u0 = 5 % обхвата груди в петлях.
 * Прибавки идут через ряд (если рядов хватает), иначе часть — в каждом ряду: при A рядах и k прибавках
 * y = A + 1 - k прибавок через ряд и x = k - y в каждом ряду подряд.
 */

data class RaglanInput(
    val gauge: Gauge,
    val chestCm: Double,
    val ease: Ease,
    val lengthCm: Double,
    val armholeCm: Double,
    val neckCm: Double,
    val sleeveCm: Double,
    val bicepsCm: Double,
    val wristCm: Double,
    val raisedBack: Boolean = true,
)

class RaglanPlan internal constructor(
    val input: RaglanInput,
    internal val m: TopDownMeasures,
    /** Набор горловины. */
    val castOn: Int,
    /** Перед и спинка в начале, без линий. */
    val front: Int,
    /** Каждый рукав в начале, без линий. */
    val sleeveTop: Int,
    val neckRibRows: Int,
    /** Ряд разметки (без прибавок). */
    val setupRow: Int,
    /** Номера кругов с прибавками (по 8 петель). */
    val incRows: List<Int>,
    /** Последний круг реглана (= глубина проймы в рядах). */
    val lastRaglanRow: Int,
    val underarm: Int,
    val frontEnd: Int,
    val sleeveEnd: Int,
    /** Петель на корпусе после разделения (с подрезами). */
    val bodyStitches: Int,
    /** Петель на рукаве после соединения. */
    val sleeveStart: Int,
    internal val sleeve: SleeveDown,
    /** Пар укороченных рядов на спинке, 0 — без них. */
    val shortPairs: Int,
    val shortStep: Int,
) {
    val k: Int get() = incRows.size
    val gauge: Gauge get() = input.gauge
    val separationRow: Int get() = lastRaglanRow + 1
    val totalAtEnd: Int get() = castOn + 8 * k
    val bodyStraightRows: Int get() = m.straightRows
    val hemRows: Int get() = m.hemRows
    val sleeveDecRows: List<Int> get() = sleeve.decRows
    val sleeveEnd2: Int get() = sleeve.endSt
    val sleeveCuffStitches: Int get() = sleeve.cuffSt
    val sleeveMainRows: Int get() = sleeve.mainRows
    val sleeveCuffRows: Int get() = sleeve.cuffRows
    val halfChest: Int get() = m.half

    /** Всего петель на круге после [row]-го круга. */
    fun stitchesAfter(row: Int): Int = castOn + 8 * incRows.count { it <= row }
}

object RaglanSweater : Pattern {
    override val id = "knit_raglan"
    override val craft = Craft.KNIT
    override val title = "Свитер реглан сверху"
    override val hint = "Без швов, от горловины вниз"
    override val intro = "Свитер вяжется целиком по кругу, начиная с горловины: сначала резинка, потом " +
        "широкая часть с косыми линиями (реглан), потом корпус и рукава. Швов почти нет, а примерять можно " +
        "прямо на ходу. Понадобятся круговые спицы 40 и 80 см, чулочные спицы или длинные круговые для рукавов " +
        "и маркеры."

    const val RAISED = "raised"

    override val inputs = Inputs.knitGauge("лицевой гладью") + listOf(
        SweaterInputs.chest(), SweaterInputs.ease(), SweaterInputs.length(), SweaterInputs.armhole(),
        SweaterInputs.neck(), SweaterInputs.sleeve(), SweaterInputs.biceps(), SweaterInputs.wrist(),
        ChoiceInput(
            RAISED, "Фасон", "Приподнять спинку",
            listOf(Option("yes", "Да"), Option("no", "Нет")), "yes",
            hint = "Укороченные ряды на спинке поднимают горловину сзади, и свитер не тянет вперёд. " +
                "Для первого свитера можно выбрать «Нет».",
            terms = listOf("short_rows"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "30",
        SweaterFields.CHEST to "96", SweaterFields.EASE to Ease.STRAIGHT.name, SweaterFields.LENGTH to "61",
        SweaterFields.ARMHOLE to "21", SweaterFields.NECK to "51", SweaterFields.SLEEVE to "44",
        SweaterFields.BICEPS to "29", SweaterFields.WRIST to "16", RAISED to "yes",
    )

    override val presetsLabel = "Подставить размер"
    override val presets = bodyPresets(
        setOf(
            SweaterFields.CHEST, SweaterFields.LENGTH, SweaterFields.ARMHOLE, SweaterFields.NECK,
            SweaterFields.SLEEVE, SweaterFields.BICEPS, SweaterFields.WRIST,
        )
    )

    override fun compute(v: Values): Calc<PatternResult> {
        val input = RaglanInput(
            v.gauge(), v.num(SweaterFields.CHEST), Ease.valueOf(v.choice(SweaterFields.EASE)),
            v.num(SweaterFields.LENGTH), v.num(SweaterFields.ARMHOLE), v.num(SweaterFields.NECK),
            v.num(SweaterFields.SLEEVE), v.num(SweaterFields.BICEPS), v.num(SweaterFields.WRIST),
            v.choice(RAISED) == "yes",
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: RaglanInput): Calc<RaglanPlan> {
        val m = when (
            val c = measure(
                TopDownIn(
                    input.gauge, input.chestCm, input.ease, input.lengthCm, input.armholeCm,
                    input.neckCm, input.sleeveCm, input.bicepsCm, input.wristCm,
                )
            )
        ) {
            is Calc.Ok -> c.value
            is Calc.Invalid -> return c
        }
        val g = input.gauge
        val n0 = m.neckSt
        val h = m.half
        val b = m.biceps

        // Раскладка набора: рукав S подбирается так, чтобы рукав и корпус вышли нужной ширины.
        val s = maxOf(2, (((b - 2 - h) + (n0 - 4) / 2.0) / 2.0).roundToInt())
        val f = (n0 - 4) / 2 - s
        if (f < 4) {
            return invalid(
                SweaterFields.NECK,
                "Горловина слишком узкая для такого рукава: на переде не остаётся петель. Увеличьте горловину.",
            )
        }

        val r = m.neckRibRows
        val depth = m.depthRows
        val avail = depth - r - 1
        if (avail < 6) {
            return invalid(
                SweaterFields.ARMHOLE,
                "Пройма слишком мелкая: после резинки горловины останется всего $avail ${if (avail == 1) "ряд" else "рядов"} " +
                    "под прибавки. Сделайте пройму глубже.",
            )
        }
        val u0 = maxOf(2, (0.05 * 2 * h).roundToInt())
        var k = ((h - f - u0) / 2.0).roundToInt()
        if (k < 3) {
            return invalid(
                SweaterFields.NECK,
                "Горловина слишком широка для такого обхвата груди: на реглан не остаётся петель. " +
                    "Уменьшите горловину или выберите более свободный фасон.",
            )
        }
        if (k > avail) {
            val need = g.cmOfRows(r + 1 + k)
            return invalid(
                SweaterFields.ARMHOLE,
                "Пройма слишком мелкая для такого обхвата груди и плотности: нужна глубина не меньше " +
                    "${fmtCm(need)} см. Сделайте пройму глубже.",
            )
        }
        var u = h - f - 2 * k
        if (u < 2) {
            k -= 1
            u += 2
        }

        // Ряды прибавок: сначала через ряд, при нехватке рядов — подряд.
        val y = if (k <= (avail + 1) / 2) k else avail + 1 - k
        val x = k - y
        val firstInc = r + 2
        val everyOther = List(y) { firstInc + 2 * it }
        val everyRound = List(x) { firstInc + 2 * (y - 1) + 1 + it }
        val incRows = everyOther + everyRound

        val sleeveStart = s + 2 + 2 * k + u
        val sd = when (val c = planSleeveDown(m, sleeveStart)) {
            is Calc.Ok -> c.value
            is Calc.Invalid -> return c
        }
        val pairs = if (input.raisedBack && s >= 3) 3 else 0
        return Calc.Ok(
            RaglanPlan(
                input = input, m = m, castOn = n0, front = f, sleeveTop = s, neckRibRows = r, setupRow = r + 1,
                incRows = incRows, lastRaglanRow = depth, underarm = u, frontEnd = f + 2 * k, sleeveEnd = s + 2 * k,
                bodyStitches = 2 * (f + 2 * k) + 2 * u, sleeveStart = sleeveStart, sleeve = sd,
                shortPairs = pairs, shortStep = if (pairs > 0) s / pairs else 0,
            )
        )
    }

    fun result(p: RaglanPlan): PatternResult {
        val g = p.gauge
        val m = p.m
        val topCm = (p.front + 2) / g.stitchesPerCm
        val sleeveTopCm = (p.sleeveTop + 2) / g.stitchesPerCm
        val yokeRows = (1..p.lastRaglanRow).map { p.stitchesAfter(it) }
        val area = areaOf(g, yokeRows) +
            areaOf(g, List(p.bodyStraightRows + p.hemRows) { p.bodyStitches }) +
            2 * areaOf(g, sleeveCounts(p.sleeve))
        val tables = listOfNotNull(raglanTable(p), sleeveTable(p.sleeve))
        return PatternResult(
            headline = "Наберите ${stitchesWord(p.castOn)}",
            summary = "Горловина ${m.inp.neckCm.let(::fmtCm)} см, реглан ${rowsWord(p.lastRaglanRow)}, корпус " +
                "${stitchesWord(p.bodyStitches)}, рукав ${stitchesWord(p.sleeveStart)}.",
            steps = describe(p),
            schematics = listOf(
                bodySchematic(
                    m, m.half, topCm, g.cmOfRows(p.lastRaglanRow),
                    "Перед и спинка одинаковые. Вверху косые линии реглана уходят к рукавам.",
                ),
                sleeveSchematic(m, p.sleeve, sleeveTopCm, g.cmOfRows(p.lastRaglanRow)),
            ),
            tables = tables,
            fabricAreaCm2 = area,
            notes = buildList {
                add("Свитер выйдет ${fmtCm(m.chestFinCm)} см по груди (мерка ${fmtCm(p.input.chestCm)} см, ${p.input.ease.hint}).")
                if (p.input.raisedBack && p.shortPairs == 0) {
                    add("Укороченные ряды на спинке пропущены: рукавов в начале слишком мало петель.")
                }
            },
        )
    }

    private fun raglanTable(p: RaglanPlan): RowTable = RowTable(
        title = "Прибавки реглана",
        note = "В каждой строке 8 новых петель: по 2 на перед, спинку и оба рукава. Между этими рядами вяжите круги без прибавок.",
        columns = listOf("Ряд", "Прибавить", "Всего петель", "Перед и спинка", "Рукав"),
        rows = p.incRows.mapIndexed { i, row ->
            val j = i + 1
            TableRow(
                listOf("$row", "+8", "${p.castOn + 8 * j}", "${p.front + 2 * j}", "${p.sleeveTop + 2 * j}"),
                highlight = true, row = row,
            )
        },
    )

    private fun describe(p: RaglanPlan): List<Step> {
        val i = p.input
        val g = p.gauge
        val m = p.m
        return buildList {
            add(
                Step(
                    "Что получится",
                    "Свитер ${fmtCm(m.chestFinCm)} см по груди (${i.ease.hint}), длина ${fmtCm(i.lengthCm)} см, " +
                        "рукав ${fmtCm(i.sleeveCm)} см. Кокетка (часть с реглан-линиями) глубиной ${fmtCm(i.armholeCm)} см " +
                        "займёт ${rowsWord(p.lastRaglanRow)}. Набор петель — ряд 0.",
                    listOf("gauge", "raglan"),
                )
            )
            add(
                Step(
                    "Набор и горловина",
                    "Наберите ${stitchesWord(p.castOn)} на круговые спицы длиной 40 см, соедините в круг, не перекручивая. " +
                        "Ряды 1–${p.neckRibRows}: резинка 1×1, около ${fmtCm(NECK_RIB_CM)} см.",
                    listOf("cast_on", "circular", "join_round", "rib1"),
                )
            )
            add(
                Step(
                    "Разметка реглана",
                    "Ряд ${p.setupRow}: провяжите лицевыми и по пути расставьте маркеры так, чтобы по кругу шли: " +
                        "${stitchesWord(p.front)} спинка, 1 петля — линия реглана, ${stitchesWord(p.sleeveTop)} рукав, 1 линия, " +
                        "${stitchesWord(p.front)} перед, 1 линия, ${stitchesWord(p.sleeveTop)} рукав, 1 линия. Проверка: " +
                        "${p.front}+${p.sleeveTop}+${p.front}+${p.sleeveTop}+4 = ${p.castOn}. Маркеры ставьте перед " +
                        "каждой линейной петлёй (4 штуки), а маркер начала круга — другого цвета.",
                    listOf("marker", "raglan_line", "stockinette"),
                )
            )
            if (p.shortPairs > 0) {
                val t = p.shortStep
                add(
                    Step(
                        "Приподнятая спинка",
                        "Это ${p.shortPairs} пары укороченных рядов, в нумерацию рядов они не входят. " +
                            "Пара 1: лицевой ряд — провяжите спинку, линию реглана и $t ${rowsOrStitches(t)} рукава, " +
                            "разверните работу; изнаночный ряд — вернитесь через спинку и пройдите за маркер начала круга " +
                            "ещё на $t ${rowsOrStitches(t)} (это конец другого рукава), разверните. Каждую следующую пару " +
                            "заходите на $t ${rowsOrStitches(t)} дальше предыдущего поворота. После последней пары " +
                            "доведите ряд до маркера начала круга и дальше вяжите кругами. На местах поворота " +
                            "оборачивайте петлю нитью, чтобы не было дырочек.",
                        listOf("short_rows", "back_raise"),
                    )
                )
            }
            val everyOtherRows = p.incRows.filterIndexed { idx, _ -> idx == 0 || p.incRows[idx] - p.incRows[idx - 1] == 2 }
            val roundRows = p.incRows.filter { it !in everyOtherRows }
            val pace = buildString {
                if (roundRows.isEmpty()) {
                    append("Прибавки через ряд: ряды ${p.incRows.first()}, ${p.incRows.first() + 2}, … ${p.incRows.last()}, ")
                    append("всего ${p.k} ${plural(p.k, "круг", "круга", "кругов")} прибавок. ")
                } else {
                    append("Сначала через ряд: ряды ${everyOtherRows.first()}–${everyOtherRows.last()} (${everyOtherRows.size} кругов с прибавками), ")
                    append("потом в каждом круге: ряды ${roundRows.first()}–${roundRows.last()} (${roundRows.size} кругов). ")
                    append("Иначе не хватило бы рядов до нужной глубины. ")
                }
            }
            add(
                Step(
                    "Прибавки реглана",
                    "Ряды ${p.setupRow + 1}–${p.lastRaglanRow}. $pace" +
                        "В круге с прибавками: провяжите до маркера, прибавка из протяжки, снимите маркер, провяжите линейную " +
                        "петлю, прибавка из протяжки. Так на каждой из 4 линий — всего 8 новых петель за круг. " +
                        "Остальные круги вяжите лицевыми без прибавок. Все номера рядов с прибавками — в таблице. " +
                        "К ряду ${p.lastRaglanRow} на спицах будет ${stitchesWord(p.totalAtEnd)}: перед и спинка " +
                        "по ${p.frontEnd}, рукава по ${p.sleeveEnd}, 4 линейные петли.",
                    listOf("m1", "marker", "raglan_line"),
                )
            )
            add(
                Step(
                    "Разделение на корпус и рукава",
                    "Ряд ${p.separationRow}: провяжите ${stitchesWord(p.frontEnd)} спинки. Следующие рукавные петли — " +
                        "${p.sleeveEnd + 2} (вместе с двумя линейными) — снимите на нить или булавку. Наберите ${stitchesWord(p.underarm)} " +
                        "под мышкой. Провяжите ${stitchesWord(p.frontEnd)} переда. Второй рукав тоже на нить. Снова " +
                        "наберите ${stitchesWord(p.underarm)} под мышкой. На корпусе стало ${stitchesWord(p.bodyStitches)} " +
                        "(${p.frontEnd}+${p.underarm}+${p.frontEnd}+${p.underarm}) — это ${fmtCm(m.chestFinCm)} см. " +
                        "Дальше вяжите корпус по кругу.",
                    listOf("holder", "cast_on", "underarm"),
                )
            )
            addAll(bodySteps(m, p.separationRow, p.bodyStitches))
            addAll(sleeveSteps(m, p.sleeve, p.underarm, p.sleeveEnd + 2))
            add(finishStep())
        }
    }

    private fun rowsOrStitches(n: Int) = plural(n, "петлю", "петли", "петель")
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val RAGLAN_TERMS: List<Term> = listOf(
    Term(
        "raglan", "Реглан",
        "Крой, где рукав продолжается до горловины, а линия соединения с корпусом идёт косо от подмышки к " +
            "шее. В вязании сверху эти четыре косые линии получаются сами: на них добавляют петли.",
    ),
    Term(
        "raglan_line", "Линия реглана",
        "Одна-две петли между перед/спинкой и рукавом. По обе стороны от неё в каждом круге прибавок " +
            "делают прибавки. Линейные петли отмечают маркерами, чтобы не потеряться.",
    ),
    Term(
        "underarm", "Подрез под мышкой",
        "Когда рукава отложены, под мышкой набирают несколько новых петель, чтобы корпус замкнулся в круг. " +
            "Потом рукав набирает такие же петли по краю этого подреза — так не остаётся дырки.",
    ),
    Term(
        "back_raise", "Приподнятая спинка",
        "Несколько пар укороченных рядов только на спинке: сзади горловина поднимается выше, чем спереди. " +
            "Так воротник не тянет назад, а свитер не задирается спереди.",
    ),
)
