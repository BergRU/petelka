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
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Круглая кокетка сверху. Схема:
 *   набор N0 (чётное) -> k кругов прибавок (3 или 4) -> T = 2(H-u) + 2(B-u) петель,
 *   где H — половина обхвата груди в петлях, B — обхват плеча в петлях, u — подрез под мышкой (4 % обхвата);
 *   в конце кокетки: спинка H-u, рукав B-u, перед H-u, рукав B-u.
 * Прибавки по кругам: коэффициент роста r = (T/N0)^(1/k); a_j = round(n_(j-1) (r-1)), последний круг
 * добирает остаток до T. В каждом круге a прибавок равномерно: n петель делятся на a частей
 * (n mod a частей на одну петлю больше) — «точно и с остатком». Каждая часть не короче 2 петель.
 * Круги прибавок стоят в рядах R + floor(j (D-R) / (k+1)), где R — ряды резинки, D — глубина кокетки.
 */

data class YokeInput(
    val gauge: Gauge,
    val chestCm: Double,
    val ease: Ease,
    val lengthCm: Double,
    val armholeCm: Double,
    val neckCm: Double,
    val sleeveCm: Double,
    val bicepsCm: Double,
    val wristCm: Double,
    val rounds: Int = 3,
)

/** Один круг прибавок: [row] — номер круга, [add] — сколько петель добавить, [from] -> [to]. */
data class YokeRound(val row: Int, val add: Int, val from: Int, val to: Int)

class YokePlan internal constructor(
    val input: YokeInput,
    internal val m: TopDownMeasures,
    val castOn: Int,
    val rounds: List<YokeRound>,
    val yokeRows: Int,
    val neckRibRows: Int,
    val underarm: Int,
    /** Спинка или перед в конце кокетки, без подреза. */
    val bodyPart: Int,
    /** Рукав в конце кокетки, без подреза. */
    val sleevePart: Int,
    val bodyStitches: Int,
    val sleeveStart: Int,
    internal val sleeve: SleeveDown,
) {
    val gauge: Gauge get() = input.gauge
    val totalAtEnd: Int get() = rounds.last().to
    val separationRow: Int get() = yokeRows + 1
    val bodyStraightRows: Int get() = m.straightRows
    val hemRows: Int get() = m.hemRows
    val halfChest: Int get() = m.half
    val sleeveDecRows: List<Int> get() = sleeve.decRows
    val sleeveMainRows: Int get() = sleeve.mainRows
    val sleeveCuffStitches: Int get() = sleeve.cuffSt
    val sleeveEnd: Int get() = sleeve.endSt
    val sleeveCuffRows: Int get() = sleeve.cuffRows

    /** Петель на круге после [row]-го круга. */
    fun stitchesAfter(row: Int): Int = rounds.lastOrNull { it.row <= row }?.to ?: castOn
}

object YokeSweater : Pattern {
    override val id = "knit_yoke"
    override val craft = Craft.KNIT
    override val title = "Свитер с круглой кокеткой"
    override val hint = "Кокетка сверху, прибавки кругами"
    override val intro = "Свитер вяжется по кругу от горловины вниз. Сначала резинка, потом широкая круглая часть " +
        "(кокетка): в нескольких кругах равномерно добавляются петли. Потом рукава откладываются, а корпус вяжется " +
        "вниз. Подойдёт и для узора по кокетке. Понадобятся круговые спицы 40 и 80 см, чулочные спицы и маркеры."

    const val ROUNDS = "rounds"

    override val inputs = Inputs.knitGauge("лицевой гладью") + listOf(
        SweaterInputs.chest(), SweaterInputs.ease(), SweaterInputs.length(), SweaterInputs.armhole(),
        SweaterInputs.neck(), SweaterInputs.sleeve(), SweaterInputs.biceps(), SweaterInputs.wrist(),
        ChoiceInput(
            ROUNDS, "Фасон", "Кругов с прибавками",
            listOf(Option("3", "3"), Option("4", "4")), "3",
            hint = "Чем больше кругов, тем плавнее растёт кокетка. Если горловина маленькая, а грудь большая — берите 4.",
            terms = listOf("yoke"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "30",
        SweaterFields.CHEST to "96", SweaterFields.EASE to Ease.STRAIGHT.name, SweaterFields.LENGTH to "61",
        SweaterFields.ARMHOLE to "22", SweaterFields.NECK to "51", SweaterFields.SLEEVE to "44",
        SweaterFields.BICEPS to "29", SweaterFields.WRIST to "16", ROUNDS to "3",
    )

    override val presetsLabel = "Подставить размер"
    override val presets = bodyPresets(
        setOf(
            SweaterFields.CHEST, SweaterFields.LENGTH, SweaterFields.ARMHOLE, SweaterFields.NECK,
            SweaterFields.SLEEVE, SweaterFields.BICEPS, SweaterFields.WRIST,
        )
    )

    override fun compute(v: Values): Calc<PatternResult> {
        val input = YokeInput(
            v.gauge(), v.num(SweaterFields.CHEST), Ease.valueOf(v.choice(SweaterFields.EASE)),
            v.num(SweaterFields.LENGTH), v.num(SweaterFields.ARMHOLE), v.num(SweaterFields.NECK),
            v.num(SweaterFields.SLEEVE), v.num(SweaterFields.BICEPS), v.num(SweaterFields.WRIST),
            v.choice(ROUNDS).toInt(),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(input: YokeInput): Calc<YokePlan> {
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
        val k = input.rounds
        val h = m.half
        val u = maxOf(2, (0.04 * 2 * h).roundToInt())
        val bodyPart = h - u
        val sleevePart = m.biceps - u
        if (sleevePart < 4 || bodyPart < 8) {
            return invalid(
                SweaterFields.BICEPS,
                "Для такого обхвата плеча и груди подрез под мышкой не помещается. Проверьте обхват плеча и плотность.",
            )
        }
        val total = 2 * bodyPart + 2 * sleevePart
        val n0 = m.neckSt
        if (total <= n0) {
            return invalid(
                SweaterFields.NECK,
                "Горловина слишком широка: прибавлять петли не нужно, кокетка не получается. " +
                    "Уменьшите горловину или выберите более свободный фасон.",
            )
        }
        val r = m.neckRibRows
        val d = m.depthRows
        if (d - r < 2 * (k + 1)) {
            return invalid(
                SweaterFields.ARMHOLE,
                "Кокетка слишком мелкая: после резинки горловины остаётся всего ${d - r} " +
                    "${plural(d - r, "ряд", "ряда", "рядов")} на $k ${plural(k, "круг", "круга", "кругов")} прибавок. Сделайте пройму глубже.",
            )
        }
        val ratio = (total.toDouble() / n0).pow(1.0 / k)
        val adds = ArrayList<Int>()
        var n = n0
        for (j in 1 until k) {
            val a = (n * (ratio - 1)).roundToInt()
            adds.add(a)
            n += a
        }
        adds.add(total - n)
        val rounds = ArrayList<YokeRound>()
        n = n0
        for (j in 1..k) {
            val a = adds[j - 1]
            if (a < 1 || a > n / 2) {
                return invalid(
                    SweaterFields.NECK,
                    "Слишком большой скачок от горловины (${stitchesWord(n0)}) до груди " +
                        "(${stitchesWord(total)} на кокетке): в круге ${j} пришлось бы прибавить ${stitchesWord(a)} " +
                        "к $n. " + if (k == 3) "Выберите 4 круга прибавок или увеличьте горловину." else "Увеличьте горловину.",
                )
            }
            rounds.add(YokeRound(r + j * (d - r) / (k + 1), a, n, n + a))
            n += a
        }
        val sd = when (val c = planSleeveDown(m, sleevePart + u)) {
            is Calc.Ok -> c.value
            is Calc.Invalid -> return c
        }
        return Calc.Ok(
            YokePlan(
                input = input, m = m, castOn = n0, rounds = rounds, yokeRows = d, neckRibRows = r, underarm = u,
                bodyPart = bodyPart, sleevePart = sleevePart, bodyStitches = 2 * bodyPart + 2 * u,
                sleeveStart = sleevePart + u, sleeve = sd,
            )
        )
    }

    fun result(p: YokePlan): PatternResult {
        val g = p.gauge
        val m = p.m
        val counts = (1..p.yokeRows).map { p.stitchesAfter(it) }
        val area = areaOf(g, counts) +
            areaOf(g, List(p.bodyStraightRows + p.hemRows) { p.bodyStitches }) +
            2 * areaOf(g, sleeveCounts(p.sleeve))
        val table = RowTable(
            title = "Круги прибавок кокетки",
            note = "Остальные круги кокетки вяжите лицевыми без прибавок.",
            columns = listOf("Ряд", "Прибавить", "Было", "Стало", "Как распределить"),
            rows = p.rounds.map {
                TableRow(listOf("${it.row}", "+${it.add}", "${it.from}", "${it.to}", spreadText(it.from, it.add)), highlight = true, row = it.row)
            },
        )
        return PatternResult(
            headline = "Наберите ${stitchesWord(p.castOn)}",
            summary = "Кокетка ${rowsWord(p.yokeRows)} с ${p.rounds.size} кругами прибавок до ${stitchesWord(p.totalAtEnd)}; " +
                "корпус ${stitchesWord(p.bodyStitches)}, рукав ${stitchesWord(p.sleeveStart)}.",
            steps = describe(p),
            schematics = listOf(
                bodySchematic(
                    m, m.half, p.castOn * p.bodyPart / p.totalAtEnd.toDouble() / g.stitchesPerCm, g.cmOfRows(p.yokeRows),
                    "Перед и спинка одинаковые. Вверху показана часть кокетки, которая приходится на перед " +
                        "(доля набора горловины в той же пропорции, что и в конце кокетки).",
                ),
                sleeveSchematic(m, p.sleeve, p.castOn * p.sleevePart / p.totalAtEnd.toDouble() / g.stitchesPerCm, g.cmOfRows(p.yokeRows)),
            ),
            tables = listOfNotNull(table, sleeveTable(p.sleeve)),
            fabricAreaCm2 = area,
            notes = listOfNotNull(
                "Свитер выйдет ${fmtCm(m.chestFinCm)} см по груди (мерка ${fmtCm(p.input.chestCm)} см, ${p.input.ease.hint}).",
                easeNote(p.input.ease, p.input.armholeCm),
            ),
        )
    }

    private fun describe(p: YokePlan): List<Step> {
        val i = p.input
        val m = p.m
        val hb = p.bodyPart / 2
        return buildList {
            add(
                Step(
                    "Что получится",
                    "Свитер ${fmtCm(m.chestFinCm)} см по груди (${i.ease.hint}), длина ${fmtCm(i.lengthCm)} см, " +
                        "рукав ${fmtCm(i.sleeveCm)} см. Кокетка глубиной ${fmtCm(i.armholeCm)} см займёт " +
                        "${rowsWord(p.yokeRows)}. Набор петель — ряд 0. В вязании по кругу «ряд» и «круг» — одно и то же: " +
                        "один оборот вокруг свитера.",
                    listOf("gauge", "yoke"),
                )
            )
            add(
                Step(
                    "Набор и горловина",
                    "Наберите ${stitchesWord(p.castOn)} эластичным способом, например на двух сложенных вместе спицах (потом " +
                        "одну уберите): обычный набор для горловины слишком тугой. Используйте круговые спицы длиной 40 см на " +
                        "1–2 номера меньше основных, соедините в круг, не перекручивая. Маркер начала круга поставьте " +
                        "посередине спинки. Ряды 1–${p.neckRibRows}: резинка 1×1, около ${fmtCm(NECK_RIB_CM)} см. " +
                        "Дальше берите основные спицы.",
                    listOf("cast_on", "elastic_cast_on", "circular", "join_round", "marker", "rib1"),
                )
            )
            val rowsText = p.rounds.joinToString("; ") {
                "ряд ${it.row}: +${it.add} (с ${it.from} до ${it.to}), ${spreadText(it.from, it.add)}"
            }
            add(
                Step(
                    "Прибавки кокетки",
                    "Ряды ${p.neckRibRows + 1}–${p.yokeRows}: лицевая гладь. В ${p.rounds.size} кругах " +
                        "добавьте петли равномерно по всему кругу: $rowsText. Остальные круги — без прибавок. " +
                        "К ряду ${p.yokeRows} на спицах будет ${stitchesWord(p.totalAtEnd)}. Когда петель станет " +
                        "много, переложите их на длинные круговые спицы (80 см).",
                    listOf("m1", "even_inc", "yoke", "circular"),
                )
            )
            add(
                Step(
                    "Разделение на корпус и рукава",
                    "Ряд ${p.separationRow}. Круг начинается посередине спинки. Провяжите ${stitchesWord(hb)} (половина спинки). " +
                        "Следующие ${stitchesWord(p.sleevePart)} снимите на нить — это рукав. Наберите ${stitchesWord(p.underarm)} " +
                        "под мышкой. Провяжите ${stitchesWord(p.bodyPart)} переда. Следующие ${stitchesWord(p.sleevePart)} — " +
                        "второй рукав, тоже на нить; снова наберите ${stitchesWord(p.underarm)}. Провяжите оставшиеся " +
                        "${stitchesWord(p.bodyPart - hb)} спинки. На корпусе стало ${stitchesWord(p.bodyStitches)} " +
                        "(${p.bodyPart}+${p.underarm}+${p.bodyPart}+${p.underarm}) — это ${fmtCm(m.chestFinCm)} см. " +
                        "Проверка кокетки: ${p.bodyPart}+${p.sleevePart}+${p.bodyPart}+${p.sleevePart} = ${p.totalAtEnd}.",
                    listOf("holder", "cast_on", "underarm"),
                )
            )
            addAll(bodySteps(m, p.separationRow, p.bodyStitches))
            addAll(sleeveSteps(m, p.sleeve, p.underarm, p.sleevePart))
            add(finishStep())
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val YOKE_TERMS: List<Term> = listOf(
    Term(
        "yoke", "Кокетка",
        "Верхняя часть свитера вокруг горловины и плеч. В круглой кокетке вяжут по кругу, а петли " +
            "добавляют в нескольких кругах, чтобы ткань расширилась от горловины до груди.",
    ),
    Term(
        "even_inc", "Равномерные прибавки",
        "Чтобы добавить, например, 30 петель на круге из 120, круг делят на 30 равных частей по 4 петли. " +
            "Провязывают 4 петли и делают прибавку из протяжки — и так по всему кругу. Если петли на части " +
            "делятся с остатком, часть частей делают на петлю длиннее — это записано в таблице.",
    ),
)
