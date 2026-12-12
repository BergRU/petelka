// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.crochet

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.GENERAL_ERROR
import io.github.bergru.petelka.engine.InputSpec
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Столбик круга: [base] — петель в 1-м круге и прибавок в каждом следующем. */
enum class CircleStitch(val title: String, val base: Int, val short: String, val termKey: String, val lift: Int) {
    SC("Столбик без накида", 6, "сбн", "sc", 0),
    HDC("Полустолбик с накидом", 8, "пссн", "hdc", 2),
    DC("Столбик с накидом", 12, "ссн", "dc", 3),
}

/** Круг [round]: петель [stitches] = [previous] + [increases]; в каждом из [increases] сегментов [plain] простых столбиков и прибавка. */
data class CircleRound(val round: Int, val previous: Int, val stitches: Int, val increases: Int, val plain: Int, val shift: Int)

/**
 * Плоский круг. Формулы (на бумаге): петель в круге n = k x n, где k — 6/8/12 для сбн/пссн/ссн
 * (длина окружности растёт на k петель за круг, как у плоского круга 2 pi r при ширине петли w:
 * k ~ 2 pi h / w, h — высота круга). Круг n делится на k сегментов по (n-2) простых столбиков и прибавке (n >= 2).
 * Чтобы прибавки соседних кругов не выстраивались «лучами» (и круг не стал многоугольником), начало
 * круга сдвигается: сначала [shift] = (n-2)/2 (целое деление) простых столбиков.
 * Диаметр после n кругов = 2 x n x высота круга; кругов = ближайшее целое к D / (2 x высота).
 * Ажурная салфетка из арок не делалась: арки требуют отдельного расчёта кратности.
 */
object CircleMotif : Pattern {
    override val id = "crochet_circle_motif"
    override val craft = Craft.CROCHET
    override val title = "Круглый мотив и салфетка"
    override val hint = "Плоский круг заданного диаметра"
    override val intro = "Плоский круг вяжется от центра по кругам: в каждом круге добавляется одно и то же число петель. " +
        "Подходит для подставки, коврика, сидушки. Свяжите маленький образец столбиками, которыми будете вязать, и измерьте его."

    const val DIAMETER = "diam"
    const val STITCH = "stitch"

    private const val MAX_ROUNDS = 150
    private const val MAX_POLY = 48

    override val inputs: List<InputSpec> = listOf(
        NumberInput(
            DIAMETER, "Размер", "Диаметр круга", "см", 5.0..200.0,
            missing = "Введите, какого диаметра должен быть круг.",
            outOfRange = "Диаметр — от 5 до 200 см.",
            hint = "Подставка — 10 см, салфетка — 25–30, сидушка — 35–40, коврик — 60 и больше.",
        ),
        ChoiceInput(
            STITCH, "Размер", "Каким столбиком вязать",
            CircleStitch.entries.map { Option(it.name, "${it.title} (${it.short})") }, CircleStitch.SC.name,
            hint = "Сбн — плотно (подставки, игрушки), пссн и ссн — мягче и быстрее (коврики, сидушки).",
            terms = listOf("sc", "hdc", "dc"),
        ),
    ) + Inputs.crochetGauge("столбиками, которыми будете вязать круг")

    override val example = mapOf(
        DIAMETER to "30", STITCH to CircleStitch.SC.name, Inputs.STITCHES to "16", Inputs.ROWS to "14",
    )

    override val presetsLabel = "Подставить изделие"
    override val presets = listOf(
        Preset("Подставка 10 см", mapOf(DIAMETER to "10", STITCH to CircleStitch.SC.name)),
        Preset("Коврик 60 см", mapOf(DIAMETER to "60", STITCH to CircleStitch.HDC.name)),
    )

    /** Таблица кругов 1..[n] для столбика с основой [k]. */
    fun rounds(k: Int, n: Int): List<CircleRound> = (1..n).map { r ->
        if (r == 1) CircleRound(1, 0, k, 0, 0, 0)
        else CircleRound(r, k * (r - 1), k * r, k, r - 2, (r - 2) / 2)
    }

    /** Круг [r] словами. */
    fun roundText(c: CircleRound, name: String): String = when {
        c.round == 1 -> "${c.stitches} $name в кольцо"
        c.plain == 0 -> "(приб) × ${c.increases}"
        c.shift == 0 -> "(${c.plain} $name, приб) × ${c.increases}"
        else -> "${c.shift} $name, (${c.plain} $name, приб) × ${c.increases - 1}, ${c.plain - c.shift} $name, приб"
    }

    /** Сколько кругов нужно на диаметр [d] при высоте круга [h] (см). */
    fun roundsFor(d: Double, h: Double): Int = maxOf(1, (d / (2 * h)).roundToInt())

    override fun compute(v: Values): Calc<PatternResult> {
        val st = CircleStitch.valueOf(v.choice(STITCH))
        val k = st.base
        val d = v.num(DIAMETER)
        val w = 10.0 / v.num(Inputs.STITCHES)
        val h = 10.0 / v.num(Inputs.ROWS)
        val n = roundsFor(d, h)
        if (n > MAX_ROUNDS) {
            return invalid(GENERAL_ERROR, "Для круга ${fmtCm(d)} см понадобится $n кругов — это слишком много. Проверьте «рядов в 10 см» или возьмите круг поменьше.")
        }
        if (n < 2) {
            return invalid(GENERAL_ERROR, "Круг ${fmtCm(d)} см выйдет всего из одного круга: так мало для такой пряжи. Возьмите диаметр побольше или пряжу потоньше.")
        }
        val list = rounds(k, n)
        val last = list.last()
        val real = 2 * n * h
        val name = st.short

        val ideal = 2 * PI * h / w
        val notes = buildList {
            if (ideal > k * 1.25) add("По вашему образцу круг может вогнуться чашей: петли получаются узкими. Если так — прибавляйте чуть чаще или возьмите более высокий столбик.")
            if (ideal < k * 0.8) add("По вашему образцу край может волноваться: прибавок многовато. Если так — возьмите более низкий столбик.")
            if (kotlin.math.abs(real - d) > 0.5) add("Из-за целого числа кругов диаметр выйдет ${fmtCm(real)} см вместо ${fmtCm(d)} см.")
            add("Если круг лежит неровно, оставьте его смочённым под грузом на сутки: это поправит форму.")
        }

        val steps = mutableListOf<Step>()
        val open = if (st.lift == 0) "Круги вяжутся по спирали, без соединения." else
            "Каждый круг замыкайте соединительным столбиком и начинайте с ${st.lift} в. п. подъёма (они считаются первым столбиком)."
        steps += Step(
            "Круг 1 — центр",
            "Кольцо амигуруми (или 2 в. п. и вязание во вторую петлю от крючка). В кольцо ${list[0].stitches} $name. $open",
            buildList { add("magic_ring"); add(st.termKey); if (st.lift == 0) add("spiral") else { add("slst"); add("turning_ch") } },
        )
        steps += Step(
            "Круг 2 — прибавки в каждой петле",
            "В каждую петлю круга 1 — по 2 $name (приб). Было ${k} петель, стало ${list[1].stitches}.",
            listOf("inc"),
        )
        if (n >= 3) {
            steps += Step(
                "Круги 3–$n — прибавки равномерно",
                "В каждом круге ровно $k прибавок: круг N делится на $k одинаковых частей из N−2 простых столбиков и одной прибавки. " +
                    "Номер круга растёт — частей по-прежнему $k, а простых столбиков в них больше на один. С круга 4 начинайте " +
                    "круг с нескольких простых столбиков (смотрите таблицу): так прибавки сдвигаются и круг остаётся круглым, а не " +
                    "становится ${k}-угольником. В последнем круге ${last.stitches} петель.",
                listOf("inc", "circle_shift"),
            )
        }
        steps += Step(
            "Размер круга",
            "Один круг добавляет ≈ ${fmtCm(h)} см к радиусу. После круга $n диаметр около ${fmtCm(real)} см. " +
                "Закончите соединительным столбиком, оборвите нить, спрячьте хвостик.",
            listOf("slst", "ends"),
        )

        val table = RowTable(
            "Круги",
            "Приб — прибавка: 2 столбика в одну петлю. В скобках повторяется $k раз.",
            listOf("Круг", "Что вязать", "Петель", "Прибавок"),
            list.map { TableRow(listOf("${it.round}", roundText(it, name), "${it.stitches}", "${it.increases}"), highlight = it.round == n, row = it.round) },
        )

        val r = real / 2
        val pts = List(MAX_POLY) { i -> Pt(r + r * cos(2 * PI * i / MAX_POLY), r + r * sin(2 * PI * i / MAX_POLY)) }
        val schematic = Schematic(
            "Круг", listOf(Region(pts)),
            listOf(
                Dim("${fmtCm(real)} см · $n ${plural(n, "круг", "круга", "кругов")}", 0.0, real, Axis.WIDTH),
                Dim("${fmtCm(real)} см", 0.0, real, Axis.HEIGHT),
            ),
        )
        return Calc.Ok(
            PatternResult(
                headline = "Свяжите $n ${plural(n, "круг", "круга", "кругов")}",
                summary = "Диаметр ${fmtCm(real)} см · ${st.title.lowercase()} · в последнем круге ${last.stitches} петель",
                steps = steps,
                schematics = listOf(schematic),
                tables = listOf(table),
                fabricAreaCm2 = PI * r * r,
                notes = notes,
            )
        )
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val CIRCLE_MOTIF_TERMS: List<Term> = listOf(
    Term(
        "circle_shift", "Сдвиг прибавок",
        "Если в каждом круге делать прибавки в одних и тех же местах, они выстроятся лучами и круг станет " +
            "многоугольником. Поэтому каждый новый круг начинают с нескольких простых столбиков — прибавки " +
            "уходят в сторону от прежних."
    ),
)
