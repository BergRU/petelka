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
enum class CircleStitch(
    val title: String, val base: Int, val short: String, val termKey: String,
    /** Петель подъёма в начале круга (0 — вяжем по спирали). */
    val lift: Int,
    /** Считается ли подъём первым столбиком круга: у ссн да, у пссн нет. */
    val liftCounts: Boolean,
) {
    SC("Столбик без накида", 6, "сбн", "sc", 0, false),
    HDC("Полустолбик с накидом", 8, "пссн", "hdc", 2, false),
    DC("Столбик с накидом", 12, "ссн", "dc", 3, true),
}

/** Круг [round]: петель [stitches] = [previous] + [increases]; в каждом из [increases] сегментов [plain] простых столбиков и прибавка. */
data class CircleRound(val round: Int, val previous: Int, val stitches: Int, val increases: Int, val plain: Int, val shift: Int)

/**
 * Плоский круг. Формулы (на бумаге): петель в круге n = k x n, где k — 6/8/12 для сбн/пссн/ссн
 * (длина окружности растёт на k петель за круг, как у плоского круга 2 pi r при ширине петли w:
 * k ~ 2 pi h / w, h — высота круга). Круг n делится на k одинаковых промежутков: между соседними прибавками ровно m = n-2 простых столбиков.
 * Чтобы прибавки соседних кругов не выстраивались «лучами» (и круг не стал многоугольником), начало
 * круга сдвигается на [shift] = s = m/2 (целое деление): «(m-s) простых, приб, (m простых, приб) x (k-1), s простых».
 * Все промежутки равны m: хвост s и голова m-s вместе дают ещё один промежуток m.
 * Радиус после n кругов = (n - 0,5) x высота круга (центральное кольцо считаем за полкруга),
 * диаметр (2n-1) x h; кругов n = ближайшее целое к D / (2h) + 0,5.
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
        else -> "${c.plain - c.shift} $name, приб, (${c.plain} $name, приб) × ${c.increases - 1}, ${c.shift} $name"
    }

    /** Сколько кругов нужно на диаметр [d] при высоте круга [h] (см). */
    fun roundsFor(d: Double, h: Double): Int = maxOf(1, (d / (2 * h) + 0.5).roundToInt())

    /** Диаметр после [n] кругов при высоте круга [h]: радиус (n - 0,5) x h. */
    fun diameterFor(n: Int, h: Double): Double = (2 * n - 1) * h

    /** Как вязать начало и конец круга у пссн и ссн (у сбн спираль, подъёма нет). */
    fun liftRule(st: CircleStitch): String = when (st) {
        CircleStitch.SC -> "Круги вяжутся по спирали: без подъёма и без соединения, начало круга отмечено маркером."
        CircleStitch.HDC -> "Каждый круг: 2 в. п. подъёма (они не считаются столбиком), потом пссн по таблице, в конце сс в первый пссн круга."
        CircleStitch.DC -> "Каждый круг: 3 в. п. подъёма — они считаются первым ссн круга (если круг начинается с прибавки, подъём — первый из двух ссн), " +
            "в конце сс в 3-ю в. п. подъёма."
    }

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
            return invalid(DIAMETER, "Круг ${fmtCm(d)} см выйдет всего из одного круга — такой пряже он мал. Возьмите диаметр побольше или пряжу потоньше.")
        }
        val list = rounds(k, n)
        val last = list.last()
        val real = diameterFor(n, h)
        val name = st.short

        val ideal = 2 * PI * h / w
        val notes = buildList {
            if (ideal > k * 1.25) add("По вашему образцу круг может вогнуться чашей: петли получаются узкими. Если так, в одном круге добавьте 2–3 лишние прибавки через равные промежутки или возьмите более высокий столбик.")
            if (ideal < k * 0.8) add("По вашему образцу край может волноваться: прибавок многовато. Если так, в одном круге замените 2–3 прибавки простыми столбиками через равные промежутки или возьмите более низкий столбик.")
            add("Первые 2–3 круга растут чуть иначе, чем по формуле: измерьте диаметр, когда круг уже заметно вырос, и при необходимости добавьте или уберите круг.")
            if (kotlin.math.abs(real - d) > 0.5) add("Из-за целого числа кругов диаметр выйдет ${fmtCm(real)} см вместо ${fmtCm(d)} см.")
            add("Если круг лежит неровно, оставьте его смочённым под грузом на сутки: это поправит форму.")
        }

        val steps = mutableListOf<Step>()
        val rule = liftRule(st)
        val ring = when (st) {
            CircleStitch.SC -> "В кольцо ${list[0].stitches} $name."
            CircleStitch.HDC -> "2 в. п. подъёма (не считаются), ${list[0].stitches} $name в кольцо, замкните сс в первый $name."
            CircleStitch.DC -> "3 в. п. подъёма (первый ссн), ${list[0].stitches - 1} $name в кольцо, замкните сс в 3-ю в. п. Всего ${list[0].stitches} $name."
        }
        steps += Step(
            "Круг 1 — центр",
            "Кольцо амигуруми (или 2 в. п. и вязание во вторую петлю от крючка). $ring " + (if (st.lift == 0) rule else ""),
            buildList { add("magic_ring"); add(st.termKey); if (st.lift == 0) add("spiral") else { add("slst"); add("turning_ch") } },
        )
        steps += Step(
            "Круг 2 — прибавки в каждой петле",
            "В каждую петлю круга 1 — по 2 $name (приб). Было $k петель, стало ${list[1].stitches}." +
                (if (st.lift != 0) " $rule" else ""),
            buildList { add("inc"); if (st.lift != 0) { add("slst"); add("turning_ch") } },
        )
        if (n >= 3) {
            steps += Step(
                "Круги 3–$n — прибавки равномерно",
                "В каждом круге ровно $k прибавок, и между соседними прибавками одинаковое число простых столбиков: " +
                    "в круге N — N−2 (круг 3: 1, круг 4: 2 и так далее). С круга 4 круг начинается не с прибавки, а " +
                    "с нескольких простых столбиков, поэтому прибавки сдвигаются и круг остаётся круглым, а не " +
                    "становится ${k}-угольником. Читайте строку таблицы слева направо. " + rule + " В последнем круге ${last.stitches} петель.",
                buildList { add("inc"); add("circle_shift"); if (st.lift != 0) { add("slst"); add("turning_ch") } },
            )
        }
        steps += Step(
            "Размер круга",
            "Один круг добавляет ≈ ${fmtCm(h)} см к радиусу, центр считаем за полкруга. После круга $n диаметр около ${fmtCm(real)} см. " +
                "Закончите соединительным столбиком, оборвите нить, спрячьте хвостик.",
            listOf("slst", "ends"),
        )

        val table = RowTable(
            "Круги",
            "Приб — прибавка: 2 столбика в одну петлю. (…) × N — повторить N раз. Промежутки между прибавками одинаковые: " +
                "хвост строки и её начало вместе тоже дают один такой промежуток. " + liftRule(st),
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
