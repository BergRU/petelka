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
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

/*
 * Реглан сверху без швов. Схема (все числа — петли):
 *   набор N0 (чётное) = 2F + 2S + 4: спинка F, линия, рукав S, линия, перед F, линия, рукав S, линия;
 *   полный круг прибавок: +8 (по 2 на каждой из 4 линий): перед/спинка +2, рукав +2 (линии не растут);
 *   «круг только для корпуса»: +4 (перед и спинка +2, рукава не растут).
 *   Всего ks полных кругов и kb кругов только для корпуса, K = ks + kb; ks полных идут первыми.
 *   Конец реглана: перед/спинка F + 2K, рукав S + 2 ks, всего N0 + 8 ks + 4 kb.
 *   Корпус = 2(F + 2K) + 2u (u — подрез под мышкой), рукав = S + 2 ks + 2 линии + u = B (обхват плеча в петлях).
 * Подбор:
 *   S0 = ((B - 2 - H) + (N0 - 4)/2) / 2 — рукав в наборе, при котором K = ks (все круги полные);
 *   S = max(S0, 6): слишком узкий рукав в наборе (меньше 6 петель) не вяжем. Тогда ширину рукава
 *   выравнивают круги «только корпус»: kb = round((H - F - 2 ks - u) / 2);
 *   ks = round((B - S - 2 - u0)/2), u = B - S - 2 - 2 ks (рукав всегда ровно B), u0 = 5 % обхвата груди.
 * Прибавки идут через ряд (если рядов хватает), иначе часть — в каждом ряду: при A рядах и K кругах
 * y = A + 1 - K кругов через ряд и x = K - y подряд.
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
    /** Номера кругов с прибавками: сначала полные (по 8), потом только для корпуса (по 4). */
    val incRows: List<Int>,
    /** Сколько из этих кругов полные (с прибавками на рукавах). */
    val fullRounds: Int,
    /** Последний круг реглана (= глубина проймы в рядах). */
    val lastRaglanRow: Int,
    val underarm: Int,
    val frontEnd: Int,
    val sleeveEnd: Int,
    /** Петель на корпусе после разделения (с подрезами). */
    val bodyStitches: Int,
    /** Петель на рукаве после соединения: ровно обхват плеча. */
    val sleeveStart: Int,
    /** Нужный обхват плеча в петлях. */
    val bicepsStitches: Int,
    internal val sleeve: SleeveDown,
    /** Пар укороченных рядов на спинке, 0 — без них. */
    val shortPairs: Int,
    val shortStep: Int,
    /** Рукав в наборе пришлось взять шире расчётного (минимум 6 петель). */
    val sleeveWidened: Boolean,
) {
    val k: Int get() = incRows.size
    val bodyOnlyRounds: Int get() = incRows.size - fullRounds
    val gauge: Gauge get() = input.gauge
    val separationRow: Int get() = lastRaglanRow + 1
    val totalAtEnd: Int get() = castOn + 8 * fullRounds + 4 * bodyOnlyRounds
    val bodyStraightRows: Int get() = m.straightRows
    val hemRows: Int get() = m.hemRows
    val sleeveDecRows: List<Int> get() = sleeve.decRows
    val sleeveEnd2: Int get() = sleeve.endSt
    val sleeveCuffStitches: Int get() = sleeve.cuffSt
    val sleeveMainRows: Int get() = sleeve.mainRows
    val sleeveCuffRows: Int get() = sleeve.cuffRows
    val halfChest: Int get() = m.half

    /** Всего петель на круге после [row]-го круга. */
    fun stitchesAfter(row: Int): Int {
        val done = incRows.count { it <= row }
        val full = minOf(done, fullRounds)
        return castOn + 8 * full + 4 * (done - full)
    }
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

    /** Рукав в наборе не меньше этого числа петель: уже не вяжется нормально. */
    private const val MIN_SLEEVE_TOP = 6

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

        // Рукав в наборе: расчётный S0, но не меньше минимума; остальное выравнивают круги «только корпус».
        val s0 = (((b - 2 - h) + (n0 - 4) / 2.0) / 2.0).roundToInt()
        val s = maxOf(MIN_SLEEVE_TOP, s0)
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
                "Пройма слишком мелкая: после резинки горловины останется всего $avail ${plural(avail, "ряд", "ряда", "рядов")} " +
                    "под прибавки. Сделайте пройму глубже.",
            )
        }
        val tooWide = "Горловина слишком широка для такого обхвата груди и рукава: на реглан не остаётся петель. " +
            "Уменьшите горловину или выберите более свободный фасон."
        val u0 = maxOf(2, (0.05 * 2 * h).roundToInt())
        var ks = ((b - s - 2 - u0) / 2.0).roundToInt()
        var u = b - s - 2 - 2 * ks
        if (u < 2) {
            ks -= 1
            u += 2
        }
        if (ks < 1) return invalid(SweaterFields.NECK, tooWide)
        val kb = maxOf(0, ((h - f - 2 * ks - u) / 2.0).roundToInt())
        val kAll = ks + kb
        if (kAll < 3) return invalid(SweaterFields.NECK, tooWide)
        if (kAll > avail) {
            val need = g.cmOfRows(r + 1 + kAll)
            return invalid(
                SweaterFields.ARMHOLE,
                "Пройма слишком мелкая для такого обхвата груди и плотности: нужна глубина не меньше " +
                    "${fmtCm(need)} см. Сделайте пройму глубже.",
            )
        }

        // Ряды прибавок: сначала через ряд, при нехватке рядов — подряд.
        val y = if (kAll <= (avail + 1) / 2) kAll else avail + 1 - kAll
        val x = kAll - y
        val firstInc = r + 2
        val everyOther = List(y) { firstInc + 2 * it }
        val everyRound = List(x) { firstInc + 2 * (y - 1) + 1 + it }
        val incRows = everyOther + everyRound

        val sleeveStart = s + 2 + 2 * ks + u
        val sd = when (val c = planSleeveDown(m, sleeveStart)) {
            is Calc.Ok -> c.value
            is Calc.Invalid -> return c
        }
        val pairs = if (input.raisedBack && s >= 3) 3 else 0
        return Calc.Ok(
            RaglanPlan(
                input = input, m = m, castOn = n0, front = f, sleeveTop = s, neckRibRows = r, setupRow = r + 1,
                incRows = incRows, fullRounds = ks, lastRaglanRow = depth, underarm = u,
                frontEnd = f + 2 * kAll, sleeveEnd = s + 2 * ks,
                bodyStitches = 2 * (f + 2 * kAll) + 2 * u, sleeveStart = sleeveStart, bicepsStitches = b,
                sleeve = sd, shortPairs = pairs, shortStep = if (pairs > 0) s / pairs else 0,
                sleeveWidened = s > s0,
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
            summary = "Горловина ${fmtCm(m.inp.neckCm)} см, реглан ${rowsWord(p.lastRaglanRow)}, корпус " +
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
                easeNote(p.input.ease, p.input.armholeCm)?.let { add(it) }
                if (p.incRows.zipWithNext().any { (a, b) -> b - a == 1 }) {
                    add(
                        "Прибавки пришлось делать в каждом круге: глубины проймы ${fmtCm(p.input.armholeCm)} см не хватает " +
                            "на все прибавки через круг. Реглан получится «крутым»: если можно, сделайте пройму на 1–3 см глубже."
                    )
                }
                if (p.sleeveWidened && p.bodyOnlyRounds > 0) {
                    add(
                        "При такой горловине рукав в наборе по расчёту вышел бы уже 6 петель, а так узко не вяжут, поэтому взято 6. Чтобы рукав остался нужной " +
                            "ширины, последние ${p.bodyOnlyRounds} ${plural(p.bodyOnlyRounds, "круг", "круга", "кругов")} прибавок " +
                            "сделаны только на переде и спинке."
                    )
                }
                if (p.input.raisedBack && p.shortPairs == 0) {
                    add("Укороченные ряды на спинке пропущены: рукавов в начале слишком мало петель.")
                }
            },
        )
    }

    private fun raglanTable(p: RaglanPlan): RowTable = RowTable(
        title = "Прибавки реглана",
        note = "В полной строке 8 новых петель: по 2 на перед, спинку и оба рукава. В строках «+4» рукава не прибавляют. " +
            "Между этими рядами вяжите круги без прибавок.",
        columns = listOf("Ряд", "Прибавить", "Всего петель", "Перед и спинка", "Рукав"),
        rows = p.incRows.mapIndexed { i, row ->
            val j = i + 1
            val full = minOf(j, p.fullRounds)
            TableRow(
                listOf(
                    "$row", if (j <= p.fullRounds) "+8" else "+4", "${p.stitchesAfter(row)}",
                    "${p.front + 2 * j}", "${p.sleeveTop + 2 * full}",
                ),
                highlight = true, row = row,
            )
        },
    )

    private fun stitchesAcc(n: Int) = plural(n, "петлю", "петли", "петель")

    private fun describe(p: RaglanPlan): List<Step> {
        val i = p.input
        val m = p.m
        return buildList {
            add(
                Step(
                    "Что получится",
                    "Свитер ${fmtCm(m.chestFinCm)} см по груди (${i.ease.hint}), длина ${fmtCm(i.lengthCm)} см, " +
                        "рукав ${fmtCm(i.sleeveCm)} см. Верхняя часть с косыми линиями реглана глубиной ${fmtCm(i.armholeCm)} см " +
                        "займёт ${rowsWord(p.lastRaglanRow)}. Набор петель — ряд 0. В вязании по кругу «ряд» и «круг» — " +
                        "одно и то же: один оборот вокруг свитера.",
                    listOf("gauge", "raglan"),
                )
            )
            add(
                Step(
                    "Набор и горловина",
                    "Наберите ${stitchesWord(p.castOn)} эластичным способом, например на двух сложенных вместе спицах (потом одну " +
                        "уберите): обычный набор для горловины слишком тугой. Используйте круговые спицы длиной 40 см на 1–2 номера " +
                        "меньше основных. Соедините в круг, не перекручивая. Ряды 1–${p.neckRibRows}: резинка 1×1, около " +
                        "${fmtCm(NECK_RIB_CM)} см. Дальше берите основные спицы.",
                    listOf("cast_on", "elastic_cast_on", "circular", "join_round", "rib1"),
                )
            )
            add(
                Step(
                    "Разметка реглана",
                    "Ряд ${p.setupRow}: провяжите лицевыми и по пути расставьте маркеры так, чтобы по кругу шли: " +
                        "${stitchesWord(p.front)} спинка, 1 петля — линия реглана, ${stitchesWord(p.sleeveTop)} рукав, 1 линия, " +
                        "${stitchesWord(p.front)} перед, 1 линия, ${stitchesWord(p.sleeveTop)} рукав, 1 линия. Проверка: " +
                        "${p.front}+${p.sleeveTop}+${p.front}+${p.sleeveTop}+4 = ${p.castOn}. Маркеры ставьте перед " +
                        "каждой линейной петлёй (4 штуки), а маркер начала круга — другого цвета: он стоит после последней " +
                        "линейной петли, то есть перед спинкой.",
                    listOf("marker", "raglan_line", "stockinette"),
                )
            )
            if (p.shortPairs > 0) {
                val t = p.shortStep
                val tw = "$t ${stitchesAcc(t)}"
                add(
                    Step(
                        "Приподнятая спинка",
                        "Вяжется после ряда ${p.setupRow} и до ряда ${p.setupRow + 1}: это ${p.shortPairs} пары укороченных рядов, " +
                            "в нумерацию рядов они не входят, а ряд ${p.setupRow + 1} вяжется уже после них. Отсчёт всегда идёт от линий " +
                            "реглана вокруг спинки. Пара 1. Лицевой ряд: провяжите спинку, линию реглана и ещё $tw рукава (сразу " +
                            "за линией). Оберните следующую петлю (обмотка) и разверните работу. Изнаночный ряд: провяжите изнаночными " +
                            "обратно через спинку до маркера начала круга, пройдите через маркер, линию реглана (последняя петля " +
                            "перед маркером) и ещё $tw второго рукава; оберните следующую петлю и разверните. Следующие пары: " +
                            "в каждом ряду дойдите до обмотки прошлой пары, провяжите обмотку вместе с её петлёй (так не будет " +
                            "дырки), добавьте ещё $tw, оберните следующую петлю и разверните. После последней пары лицевыми " +
                            "проходите вперёд до маркера начала круга, снова провязывая обмотки вместе с петлями. Теперь вяжите " +
                            "ряд ${p.setupRow + 1}.",
                        listOf("short_rows", "wrap_turn", "back_raise"),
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
            val bodyOnly = if (p.bodyOnlyRounds > 0) {
                val rows = p.incRows.takeLast(p.bodyOnlyRounds)
                " В последних ${p.bodyOnlyRounds} ${plural(p.bodyOnlyRounds, "круге", "кругах", "кругах")} прибавок " +
                    "(${if (rows.size == 1) "ряд ${rows.first()}" else "ряды ${rows.first()}–${rows.last()}"}) прибавляйте " +
                    "только на переде и спинке: на линиях рукавов прибавки не делайте (за круг +4). Так рукав останется нужной ширины."
            } else {
                ""
            }
            add(
                Step(
                    "Прибавки реглана",
                    "Ряды ${p.setupRow + 1}–${p.lastRaglanRow}. $pace" +
                        "В круге с прибавками: провяжите до маркера, прибавка из протяжки, снимите маркер, провяжите линейную " +
                        "петлю, прибавка из протяжки. Так на каждой из 4 линий — всего 8 новых петель за круг.$bodyOnly " +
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
                        "под мышкой (простым набором на спицу). Провяжите ${stitchesWord(p.frontEnd)} переда. Второй рукав тоже на " +
                        "нить. Снова наберите ${stitchesWord(p.underarm)} под мышкой. На корпусе стало ${stitchesWord(p.bodyStitches)} " +
                        "(${p.frontEnd}+${p.underarm}+${p.frontEnd}+${p.underarm}) — это около ${fmtCm(p.bodyStitches / p.gauge.stitchesPerCm)} см. " +
                        "Дальше вяжите корпус по кругу.",
                    listOf("holder", "cast_on", "underarm"),
                )
            )
            addAll(bodySteps(m, p.separationRow, p.bodyStitches))
            addAll(sleeveSteps(m, p.sleeve, p.underarm, p.sleeveEnd + 2))
            add(finishStep())
        }
    }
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
        "Одна петля между перед/спинкой и рукавом. По обе стороны от неё в каждом круге прибавок " +
            "делают прибавки. Линейные петли отмечают маркерами, чтобы не потеряться.",
    ),
    Term(
        "underarm", "Подрез под мышкой",
        "Когда рукава отложены, под мышкой набирают несколько новых петель, чтобы корпус замкнулся в круг. " +
            "Потом рукав поднимает такие же петли по краю этого подреза — так не остаётся дырки.",
    ),
    Term(
        "back_raise", "Приподнятая спинка",
        "Несколько пар укороченных рядов только на спинке: сзади горловина поднимается выше, чем спереди. " +
            "Так воротник не тянет назад, а свитер не задирается спереди.",
    ),
    Term(
        "wrap_turn", "Обмотка при развороте",
        "Перед разворотом укороченного ряда следующую петлю снимают на правую спицу, нить перекладывают " +
            "на другую сторону работы, петлю возвращают на левую спицу и разворачиваются. Позже обмотку " +
            "провязывают вместе с её петлёй — на месте поворота нет дырки.",
    ),
    Term(
        "elastic_cast_on", "Эластичный набор",
        "Горловина должна растягиваться, чтобы голова проходила. Наберите петли обычным способом, но на " +
            "две сложенные вместе спицы: петли выйдут свободнее. Перед первым рядом одну спицу выньте.",
    ),
)
