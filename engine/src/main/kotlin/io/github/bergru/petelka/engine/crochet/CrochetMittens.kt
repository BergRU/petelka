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
import io.github.bergru.petelka.engine.knit.HAND_SIZES
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rect
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

/** Один круг сужения: сколько петель было и стало. */
internal data class TaperRound(val decreasing: Boolean, val before: Int, val after: Int) {
    /** Между углами — столько сбн (в каждом из двух углов ещё по 2 убавки подряд). */
    val plain: Int get() = before / 2 - 4
}

/**
 * Сужение круга (кончик варежки и пальца, пятка-вставка): убавки только в двух углах, по 2 подряд,
 * то есть 4 петли за круг. Идёт до 8 петель (или до 6, если петель с самого начала не кратно 4),
 * потом петли стягивают. Первые [spaced] убавок делаются через круг — так кончик получается нужной высоты.
 */
internal class Taper(val start: Int, targetRows: Int) {
    val finalStitches: Int = if (start % 4 == 0) minOf(start, 8) else minOf(start, 6)
    val decreaseRounds: Int = (start - finalStitches) / 4
    val spaced: Int = if (decreaseRounds == 0) 0 else (targetRows - decreaseRounds).coerceIn(0, decreaseRounds - 1)
    val rounds: List<TaperRound> = buildList {
        var cur = start
        for (i in 1..decreaseRounds) {
            add(TaperRound(true, cur, cur - 4))
            cur -= 4
            if (i <= spaced) add(TaperRound(false, cur, cur))
        }
    }
    val rows: Int get() = rounds.size

    /** Как вязать круг: текст для таблицы. */
    fun describe(r: TaperRound): String =
        if (!r.decreasing) "сбн в каждую петлю" else "2 раза: 2 убавки подряд, ${r.plain} сбн"
}

internal fun taperTable(title: String, note: String?, taper: Taper, firstRow: Int): RowTable = RowTable(
    title, note, listOf("Круг", "Что вязать", "Петель"),
    taper.rounds.mapIndexed { i, r ->
        TableRow(listOf("${firstRow + i}", taper.describe(r), "${r.after}"), highlight = r.decreasing, row = firstRow + i)
    },
)

/** «5 кругов»: в вязании по кругу считаем круги, а не ряды. */
internal fun hfRoundsWord(n: Int) = "$n ${plural(n, "круг", "круга", "кругов")}"

/** «круг 7» или «круги 3–9». */
internal fun hfRoundsRange(from: Int, to: Int) = if (from == to) "круг $from" else "круги $from–$to"

internal fun hfCap(text: String) = text.replaceFirstChar { it.uppercase() }

/** Меньше 16 петель в круге не бывает; если из-за этого изделие больше мерки на четверть и более — предупредить. */
internal fun oversizeNote(stitches: Int, targetStitches: Double, what: String): String? {
    val ratio = stitches / targetStitches
    if (ratio < 1.25) return null
    val pct = ((ratio - 1) * 100).roundToInt()
    return "Из-за минимума в $MIN_ROUND_STITCHES петель в круге $what выйдет больше мерки примерно на $pct %. " +
        "Возьмите более тонкую пряжу и крючок поменьше — тогда петель на мерку будет больше."
}

internal const val MIN_ROUND_STITCHES = 16

/** Площадь по кругам: каждая петля занимает 1/(петель в см) × 1/(кругов в см). */
internal fun areaOfRounds(stitches: List<Int>, stPerCm: Double, rowsPerCm: Double): Double =
    stitches.sum() / stPerCm / rowsPerCm

/** Посадка: на сколько обхват варежки больше мерки. Столбики почти не тянутся, поэтому запас небольшой. */
enum class MittenFit(val title: String, val ease: Double) {
    SNUG("Плотно", 0.0),
    REGULAR("Обычно", 0.05),
    LOOSE("Свободно", 0.10),
}

/**
 * Образец для пресета. Обхват ладони, длина кисти и большого пальца — из общей таблицы [HAND_SIZES].
 * Остальное выведено своими прикидками: от запястья до основания большого ≈ 0,32 длины кисти
 * (длина кисти − длина большого пальца, но не меньше), обхват большого ≈ 0,33 обхвата ладони,
 * манжета 4 см у детей (ладонь до 16 см), 6 см у подростков и женщин, 8 см у мужчин.
 */
internal data class MittenSize(
    val title: String, val palm: Double, val hand: Double, val thumbBase: Double,
    val thumbLen: Double, val thumbCirc: Double, val cuff: Double,
)

private fun round05(x: Double) = (x * 2).roundToInt() / 2.0

internal val CROCHET_MITTEN_SIZES = HAND_SIZES.map {
    MittenSize(
        it.title, it.palmCm, it.lengthCm, round05(it.lengthCm * 0.32), it.thumbCm,
        round05(it.palmCm * 0.33),
        cuff = when { it.palmCm <= 16.0 -> 4.0; it.title.startsWith("Мужские") -> 8.0; else -> 6.0 },
    )
}

/** Всё, что посчитано для варежки. Номера кругов сквозные, от первого круга манжеты. */
data class CrochetMittenPlan(
    val stitches: Int,
    val circumferenceCm: Double,
    val cuffRows: Int,
    /** Круги ладони между манжетой и отверстием. */
    val palmRows: Int,
    val holeRound: Int,
    /** Воздушных петель в отверстии (и столько же петель пропускается). */
    val holeChain: Int,
    /** Сколько сбн вязать в круге отверстия до цепочки. */
    val holeShift: Int,
    /** Для зеркальной варежки: сколько сбн до цепочки, чтобы отверстие было у другого края того же слоя. */
    val mirrorShift: Int,
    /** Сколько петель в круге дала бы мерка (до округления и минимума). */
    val targetStitches: Double,
    /** Круги ладони выше отверстия до кончика. */
    val plainRows: Int,
    val firstTipRound: Int,
    val lastRound: Int,
    val tipRows: Int,
    val tipFinalStitches: Int,
    val thumbStitches: Int,
    val thumbPlainRows: Int,
    val thumbTipRows: Int,
    val thumbRows: Int,
    val thumbFinalStitches: Int,
)

object CrochetMittens : Pattern {
    override val id = "crochet_mittens"
    override val craft = Craft.CROCHET
    override val title = "Варежки крючком"
    override val hint = "По кругу, отверстие для пальца"
    override val intro = "Варежка вяжется по кругу снизу вверх одним столбиком без накида (сбн): манжета, ладонь " +
        "с отверстием под большой палец и закруглённый кончик. Потом палец вяжется вокруг отверстия. " +
        "Понадобятся крючок, маркер (булавка) и мерки кисти."

    const val PALM = "palm"
    const val HAND = "hand"
    const val THUMB_BASE = "thumb_base"
    const val THUMB_LEN = "thumb_len"
    const val THUMB_CIRC = "thumb_circ"
    const val CUFF = "cuff"
    const val FIT = "fit"

    /** Палец вяжется чуть уже мерки, чтобы не болтался. */
    private const val THUMB_EASE = -0.10
    private const val MIN_STITCHES = MIN_ROUND_STITCHES
    private const val MIN_HOLE = 3
    private const val HOLE_SHIFT = 2

    override val inputs = Inputs.crochetGauge() + listOf(
        NumberInput(
            PALM, "Мерки кисти", "Обхват ладони", "см", 10.0..30.0,
            missing = "Введите обхват ладони или выберите размер в списке.",
            outOfRange = "Обхват ладони бывает от 10 см (малыш) до 30 см.",
            hint = "Ленту обведите вокруг ладони по косточкам у основания пальцев, большой палец не включайте.",
        ),
        NumberInput(
            HAND, "Мерки кисти", "Длина ладони", "см", 8.0..26.0,
            missing = "Введите длину от запястья до кончика среднего пальца.",
            outOfRange = "Длина кисти бывает от 8 до 26 см.",
            hint = "От косточки запястья до кончика среднего пальца. Манжета сюда не входит.",
        ),
        NumberInput(
            THUMB_BASE, "Мерки кисти", "От запястья до большого пальца", "см", 2.0..12.0,
            missing = "Введите расстояние от запястья до основания большого пальца.",
            outOfRange = "Обычно от 2 до 12 см.",
            hint = "От косточки запястья до развилки между большим и указательным пальцами.",
        ),
        NumberInput(
            THUMB_LEN, "Мерки кисти", "Длина большого пальца", "см", 2.5..10.0,
            missing = "Введите длину большого пальца.",
            outOfRange = "Длина большого пальца бывает от 2,5 до 10 см.",
            hint = "От развилки до кончика пальца.",
        ),
        NumberInput(
            THUMB_CIRC, "Мерки кисти", "Обхват большого пальца", "см", 3.5..10.0,
            missing = "Введите обхват большого пальца.",
            outOfRange = "Обхват большого пальца бывает от 3,5 до 10 см.",
            hint = "Вокруг самой толстой части пальца.",
        ),
        NumberInput(
            CUFF, "Мерки кисти", "Длина манжеты", "см", 1.0..20.0,
            missing = "Введите длину манжеты.",
            outOfRange = "Манжета обычно от 1 до 20 см.",
            hint = "Часть варежки на запястье, до начала ладони.",
        ),
        ChoiceInput(
            FIT, "Фасон", "Как сидит", MittenFit.entries.map { Option(it.name, it.title) }, MittenFit.REGULAR.name,
            hint = "Вязаное крючком полотно почти не тянется, поэтому «Обычно» оставляет небольшой запас.",
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "22", Inputs.ROWS to "24", PALM to "20", HAND to "18.5", THUMB_BASE to "6",
        THUMB_LEN to "6.5", THUMB_CIRC to "6.5", CUFF to "7", FIT to MittenFit.REGULAR.name,
    )

    override val presetsLabel = "Подставить размер по возрасту"
    override val presets = CROCHET_MITTEN_SIZES.map {
        Preset(
            it.title,
            mapOf(
                PALM to fmtCm(it.palm), HAND to fmtCm(it.hand), THUMB_BASE to fmtCm(it.thumbBase),
                THUMB_LEN to fmtCm(it.thumbLen), THUMB_CIRC to fmtCm(it.thumbCirc), CUFF to fmtCm(it.cuff),
            ),
        )
    }

    /** Расчёт варежки: сам план и его разбор по шагам нужны тестам отдельно от текстов. */
    internal class Calculated(val plan: CrochetMittenPlan, val tip: Taper, val thumbTip: Taper, val s: Double, val rpc: Double)

    internal fun plan(v: Values): Calc<Calculated> {
        val g = v.gauge()
        val s = g.stitchesPerCm
        val rpc = g.rowsPerCm
        val fit = MittenFit.valueOf(v.choice(FIT))
        val handCm = v.num(HAND)

        // Обхват в петлях: мерка с запасом, кратно 4 (убавки на кончике — в двух углах по 2).
        val target = v.num(PALM) * (1 + fit.ease) * s
        val n = maxOf(MIN_STITCHES, (target / 4).roundToInt() * 4)
        val circ = n / s

        // Вокруг отверстия набирается 2h + 2 петли: h по цепочке, h с низа, по 1 с боков.
        val thumbTarget = v.num(THUMB_CIRC) * (1 + THUMB_EASE) * s
        val h = maxOf(MIN_HOLE, ((thumbTarget - 2) / 2).roundToInt())
        val t = 2 * h + 2
        if (h > n / 2 - 4) {
            return invalid(
                GENERAL_ERROR,
                "Отверстие под большой палец ($h в. п.) не помещается в половину ладони (${n / 2} петель). " +
                    "Проверьте обхват ладони и обхват большого пальца или возьмите крючок потоньше.",
            )
        }

        val cuffRows = maxOf(1, g.rowsFor(v.num(CUFF)))
        val tip = Taper(n, g.rowsFor(circ / 6))
        val handRows = g.rowsFor(handCm)
        val palmRows = maxOf(1, g.rowsFor(v.num(THUMB_BASE)))
        val plainRows = handRows - tip.rows - palmRows - 1
        if (plainRows < 1) {
            return invalid(
                GENERAL_ERROR,
                "Ладонь слишком короткая: до развилки ${hfRoundsWord(palmRows)}, отверстие — 1 круг, кончик — " +
                    "${hfRoundsWord(tip.rows)}, а вся ладонь — только ${hfRoundsWord(handRows)} (${fmtCm(handCm)} см). " +
                    "Увеличьте длину ладони или уменьшите расстояние от запястья до большого пальца.",
            )
        }
        val holeRound = cuffRows + palmRows + 1
        val thumbTip = Taper(t, g.rowsFor(v.num(THUMB_CIRC) / 4))
        val thumbRows = maxOf(1 + thumbTip.rows, g.rowsFor(v.num(THUMB_LEN)))
        val plan = CrochetMittenPlan(
            stitches = n, circumferenceCm = circ, cuffRows = cuffRows, palmRows = palmRows,
            holeRound = holeRound, holeChain = h, holeShift = HOLE_SHIFT, mirrorShift = n / 2 - HOLE_SHIFT - h, targetStitches = target, plainRows = plainRows,
            firstTipRound = holeRound + plainRows + 1, lastRound = cuffRows + handRows,
            tipRows = tip.rows, tipFinalStitches = tip.finalStitches,
            thumbStitches = t, thumbPlainRows = thumbRows - 1 - thumbTip.rows, thumbTipRows = thumbTip.rows,
            thumbRows = thumbRows, thumbFinalStitches = thumbTip.finalStitches,
        )
        return Calc.Ok(Calculated(plan, tip, thumbTip, s, rpc))
    }

    override fun compute(v: Values): Calc<PatternResult> = when (val c = plan(v)) {
        is Calc.Invalid -> c
        is Calc.Ok -> Calc.Ok(result(c.value))
    }

    internal fun roundsOf(c: Calculated): List<Int> = with(c.plan) {
        List(cuffRows + palmRows) { stitches } + stitches + List(plainRows) { stitches } + c.tip.rounds.map { it.after }
    }

    internal fun thumbRoundsOf(c: Calculated): List<Int> = with(c.plan) {
        listOf(thumbStitches) + List(thumbPlainRows) { thumbStitches } + c.thumbTip.rounds.map { it.after }
    }

    internal fun result(c: Calculated): PatternResult {
        val p = c.plan
        val tip = c.tip
        val thumbTip = c.thumbTip
        val s = c.s
        val rpc = c.rpc
        val n = p.stitches
        val h = p.holeChain
        val t = p.thumbStitches
        val cuffEnd = p.cuffRows
        val palmEnd = p.cuffRows + p.palmRows
        val plainStart = p.holeRound + 1
        val plainEnd = p.firstTipRound - 1
        val mirrorShift = p.mirrorShift
        val steps = listOf(
            Step(
                "Перед началом",
                "Свяжите образец сбн и посчитайте петли и круги в 10 см. Варежка вяжется по спирали: круги " +
                    "не замыкайте, а начало круга отметьте маркером и переносите его на каждом круге. " +
                    "Начало круга — боковой край варежки. В каждом круге ${stitchesWord(n)}.",
                listOf("gauge", "sc", "spiral", "marker"),
            ),
            Step(
                "Манжета: ${(hfRoundsRange(1, cuffEnd))}",
                "Свяжите $n в. п. и замкните их в кольцо соединительным столбиком, не перекрутив цепочку. " +
                    "${hfCap(hfRoundsRange(1, cuffEnd))}: по одному сбн в каждую петлю, ${stitchesWord(n)} в круге. " +
                    "Если запястье заметно уже ладони, манжету вяжите крючком на размер меньше.",
                listOf("ch", "slst", "sc", "spiral"),
            ),
            Step(
                "Ладонь до отверстия: ${(hfRoundsRange(cuffEnd + 1, palmEnd))}",
                "${hfRoundsWord(p.palmRows)} по сбн в каждую петлю, ${stitchesWord(n)} в круге.",
                listOf("sc"),
            ),
            Step(
                "Отверстие под палец: круг ${p.holeRound}",
                "Свяжите ${p.holeShift} сбн, затем $h в. п., пропустите $h петель предыдущего круга " +
                    "и вяжите сбн в каждую следующую петлю до конца круга (${n - p.holeShift - h} сбн). " +
                    "В круге снова ${stitchesWord(n)}. Для второй варежки (на другую руку) отверстие делайте " +
                    "у противоположного края того же слоя: свяжите $mirrorShift сбн вместо ${p.holeShift}, затем " +
                    "$h в. п., пропустите $h петель и вяжите сбн до конца круга (${n - mirrorShift - h} сбн).",
                listOf("cm_thumb_hole", "ch", "sc"),
            ),
            Step(
                "Ладонь выше отверстия: ${(hfRoundsRange(plainStart, plainEnd))}",
                "${hfRoundsWord(p.plainRows)}: по сбн в каждую петлю, а над отверстием — в каждую воздушную петлю " +
                    "цепочки. Петель в круге по-прежнему $n.",
                listOf("sc"),
            ),
            Step(
                "Кончик: ${(hfRoundsRange(p.firstTipRound, p.lastRound))}",
                "${hfRoundsWord(p.tipRows)} с убавками в двух углах (в начале круга и ровно напротив): по 2 убавки подряд, " +
                    "между углами — сбн. Что вязать в каждом круге — в таблице ниже, в конце останется " +
                    "${stitchesWord(p.tipFinalStitches)}. Оборвите нить, оставив хвост 15 см, протяните его через " +
                    "последние петли, затяните и спрячьте.",
                listOf("cm_tip_dec", "dec", "gather", "ends"),
            ),
            Step(
                "Большой палец: ${hfRoundsWord(p.thumbRows)}",
                "Вставьте крючок в угол отверстия и закрепите нить. Круг 1: ${stitchesWord(t)}. Сначала 1 сбн в боковой " +
                    "угол отверстия — здесь начало круга, поставьте маркер. Затем по сбн в каждую из $h воздушных петель " +
                    "цепочки (в свободные петли с обратной стороны цепочки), 1 сбн в другой боковой угол и по сбн " +
                    "в каждую из $h пропущенных петель с другой стороны отверстия. Два боковых угла — это те самые " +
                    "два угла, где потом идут убавки. " +
                    (if (p.thumbPlainRows > 0) "${hfCap(hfRoundsRange(2, 1 + p.thumbPlainRows))}: сбн в каждую петлю. " else "") +
                    (if (p.thumbTipRows > 0) "${hfCap(hfRoundsRange(2 + p.thumbPlainRows, p.thumbRows))}: кончик: в каждом из двух углов по 2 убавки подряд, как в таблице пальца. " else "") +
                    "Последние ${stitchesWord(p.thumbFinalStitches)} стяните хвостом нити.",
                listOf("cm_thumb_pick", "sc", "dec", "cm_tip_dec", "marker", "gather"),
            ),
            Step(
                "Вторая варежка и отделка",
                "Свяжите вторую так же, но отверстие сместите, как написано выше, — получится пара, а не две " +
                    "одинаковые. Спрячьте хвосты нити и слегка отпарьте варежки.",
                listOf("ends", "blocking"),
            ),
        )

        val area = areaOfRounds(roundsOf(c), s, rpc) + areaOfRounds(thumbRoundsOf(c), s, rpc)

        val tables = buildList {
            add(taperTable("Кончик варежки", "Убавки — в двух углах: у начала круга и напротив.", tip, p.firstTipRound))
            if (thumbTip.rows > 0) {
                add(taperTable("Кончик большого пальца", "Круг 1 пальца — набор петель вокруг отверстия.", thumbTip, 2 + p.thumbPlainRows))
            }
        }

        val w = p.circumferenceCm / 2
        val cuffCm = p.cuffRows / rpc
        val bodyTop = (p.lastRound - p.tipRows) / rpc
        val total = p.lastRound / rpc
        val tw = w * p.tipFinalStitches / n
        val mitten = Schematic(
            "Варежка плашмя",
            listOf(
                Region(rect(0.0, 0.0, w, cuffCm), tone = 1),
                Region(rect(0.0, cuffCm, w, bodyTop)),
                Region(listOf(Pt(0.0, bodyTop), Pt(w, bodyTop), Pt((w + tw) / 2, total), Pt((w - tw) / 2, total)), tone = 2),
            ),
            listOf(
                Dim("манжета ${fmtCm(cuffCm)}", 0.0, cuffCm, Axis.HEIGHT),
                Dim("ладонь ${fmtCm(bodyTop - cuffCm)}", cuffCm, bodyTop, Axis.HEIGHT),
                Dim("кончик ${fmtCm(total - bodyTop)}", bodyTop, total, Axis.HEIGHT),
                Dim("ширина ${fmtCm(w)}", 0.0, w, Axis.WIDTH),
            ),
            "Половина обхвата: полукруг из ${stitchesWord(n / 2)}.",
        )
        val thumbH = p.thumbRows / rpc
        val thumbBody = (p.thumbRows - p.thumbTipRows) / rpc
        val thw = t / s / 2
        val ttw = thw * p.thumbFinalStitches / t
        val thumb = Schematic(
            "Большой палец плашмя",
            listOf(
                Region(rect(0.0, 0.0, thw, thumbBody)),
                Region(listOf(Pt(0.0, thumbBody), Pt(thw, thumbBody), Pt((thw + ttw) / 2, thumbH), Pt((thw - ttw) / 2, thumbH)), tone = 2),
            ),
            listOf(Dim("длина ${fmtCm(thumbH)}", 0.0, thumbH, Axis.HEIGHT), Dim("ширина ${fmtCm(thw)}", 0.0, thw, Axis.WIDTH)),
        )

        val notes = buildList {
            add("Отверстие под палец — $h в. п., вокруг него набирается ${stitchesWord(t)}.")
            oversizeNote(n, p.targetStitches, "варежка")?.let { add(it) }
            if (n / 2 - h < 10) add("Отверстие занимает большую часть ладони — примерьте варежку до кончика.")
        }
        return PatternResult(
            headline = "Свяжите $n в. п. и замкните в кольцо",
            summary = "${stitchesWord(n)} в круге, ${hfRoundsWord(p.lastRound)} (${fmtCm(total)} см); " +
                "палец — ${stitchesWord(t)} и ${hfRoundsWord(p.thumbRows)}",
            steps = steps,
            schematics = listOf(mitten, thumb),
            tables = tables,
            fabricAreaCm2 = area,
            notes = notes,
        )
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val CROCHET_MITTEN_TERMS: List<Term> = listOf(
    Term(
        "cm_thumb_hole", "Отверстие под большой палец",
        "В круге вяжут цепочку из воздушных петель, а столько же петель предыдущего круга пропускают — " +
            "крючок в них не вводят. Получается окошко. На следующем круге столбики вяжут прямо в цепочку, " +
            "и круг снова полный.",
    ),
    Term(
        "cm_thumb_pick", "Палец вокруг отверстия",
        "Нить закрепляют в углу окошка и вяжут по кругу сбн: в цепочку, в бока и в петли с другой " +
            "стороны окошка. Эти петли становятся первым кругом пальца, дальше его вяжут по кругу вверх.",
    ),
    Term(
        "cm_tip_dec", "Кончик с убавками в углах",
        "Убавки идут не по всему кругу, а в двух местах — в углах варежки: у начала круга и напротив. " +
            "В каждом углу связывают подряд две пары петель вместе. Варежка сужается ровно с двух " +
            "сторон и выходит плоским закруглённым кончиком.",
    ),
)
