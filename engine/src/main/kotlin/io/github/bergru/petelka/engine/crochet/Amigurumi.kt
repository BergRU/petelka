// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.crochet

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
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
import io.github.bergru.petelka.engine.ShowIf
import io.github.bergru.petelka.engine.Schematic
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.engine.Term
import io.github.bergru.petelka.engine.Values
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.invalid
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ───────────── строитель кругов по спирали ─────────────

enum class RoundKind { RING, INC, STRAIGHT, DEC }

/**
 * Один круг. [perSeg] — сколько петель приходится на один «сегмент» после круга (сегментов
 * всего [RoundBuilder.segs]); [at] — место прибавки или убавки внутри сегмента (с нуля), -1 — нет.
 */
data class AmiRound(
    val number: Int,
    val kind: RoundKind,
    val text: String,
    val stitches: Int,
    val perSeg: Int,
    val at: Int = -1,
)

internal fun cyclicDist(a: Int, b: Int, len: Int): Int {
    val d = ((a - b) % len + len) % len
    return min(d, len - d)
}

/**
 * Выбрать место прибавки или убавки как можно дальше от [avoid] (по кругу длиной [len]).
 * Так прибавки соседних кругов не встают друг над другом, и фигура выходит круглой, а не шестигранной.
 * Если места равноценны, берём правее: без запретных мест это классическое «(n сбн, приб)».
 */
internal fun pickFar(len: Int, range: IntRange, avoid: Collection<Int>): Int =
    range.maxWithOrNull(
        compareBy<Int>({ c -> if (avoid.isEmpty()) Int.MAX_VALUE else avoid.minOf { cyclicDist(c, it, len) } }, { it })
    ) ?: error("пустой диапазон")

/**
 * Круги «диска»: в круге k на каждый из [segs] сегментов приходится k петель, всего [segs]·k
 * (плюс [side] прямых петель с каждой из двух сторон — овал). Ровно [segs] прибавок на круг, каждый
 * раз в новом месте. [st] — название столбика («сбн»).
 *
 * Сегмент круга k−1 разбирает k−1 петель: (k−2) сбн и одна прибавка (две петли в одну) дают k петель.
 * Убавка в сегменте из m петель: (m−2) сбн и одна убавка (две петли в одну) дают m−1.
 */
class RoundBuilder(val side: Int, val segs: Int, val st: String, private val ringText: String) {
    val rounds = mutableListOf<AmiRound>()
    var perSeg = 0
        private set
    private var incAt: Int? = null
    private var decAt: Int? = null

    fun count(k: Int) = 2 * side + segs * k

    private fun part(n: Int) = if (n > 0) "$n $st" else null

    private fun repeated(unit: String): String =
        if (side == 0) "($unit) × $segs"
        else "($unit) × ${segs / 2}, $side $st, ($unit) × ${segs / 2}, $side $st"

    fun ring() {
        perSeg = 1
        rounds += AmiRound(1, RoundKind.RING, ringText, count(1), 1)
    }

    fun inc() {
        val len = perSeg
        // Прошлая прибавка заняла места c и c+1 нового сегмента — туда не прибавляем.
        val c = pickFar(len, 0 until len, incAt?.let { listOf(it, it + 1) }.orEmpty())
        val unit = listOfNotNull(part(c), "приб", part(len - 1 - c)).joinToString(", ")
        perSeg++
        incAt = c
        decAt = null
        rounds += AmiRound(rounds.size + 1, RoundKind.INC, repeated(unit), count(perSeg), perSeg, c)
    }

    fun straight() {
        rounds += AmiRound(rounds.size + 1, RoundKind.STRAIGHT, "${count(perSeg)} $st по кругу", count(perSeg), perSeg)
    }

    fun dec() {
        val m = perSeg
        require(m >= 2) { "убавлять нечего" }
        val avoid = buildList {
            decAt?.let { add(it - 1); add(it) }
            incAt?.let { add(it) }
        }
        val c = pickFar(m, 0..(m - 2), avoid)
        val unit = listOfNotNull(part(c), "убав", part(m - 2 - c)).joinToString(", ")
        perSeg--
        decAt = c
        incAt = null
        rounds += AmiRound(rounds.size + 1, RoundKind.DEC, repeated(unit), count(perSeg), perSeg, c)
    }
}

internal fun roundsWord(n: Int) = "$n ${plural(n, "круг", "круга", "кругов")}"

internal fun roundsRange(from: Int, to: Int) = if (from == to) "Круг $from" else "Круги $from–$to"

// ───────────── изделие ─────────────

enum class AmiShape(val title: String) {
    BALL("Шар"), CYLINDER("Цилиндр"), CONE("Конус"), OVAL("Овал, яйцо")
}

data class AmiInput(
    val gauge: Gauge,
    val shape: AmiShape,
    val diamCm: Double,
    val heightCm: Double,
    val lid: Boolean = true,
)

data class AmiPlan(
    val input: AmiInput,
    val rounds: List<AmiRound>,
    /** Наибольшее число петель на сегмент (дно, экватор): 6·[maxPerSeg] круглых петель в круге. */
    val maxPerSeg: Int,
    /** Прямых петель с каждой стороны овала (0 — фигура круглая). */
    val side: Int,
    /** Прямые круги: у шара и овала — на экваторе, у цилиндра — стенка, у конуса — без прибавок. */
    val straightRounds: Int,
    /** Диаметр после округления до кратного 6 петель. */
    val diamCm: Double,
    val heightCm: Double,
    val lengthCm: Double,
) {
    val gauge: Gauge get() = input.gauge
    val totalStitches: Int get() = rounds.sumOf { it.stitches }

    /** Площадь полотна: петли × площадь одной петли (ширина × высота ряда по образцу). */
    val stitchAreaCm2: Double get() = totalStitches / gauge.stitchesPerCm / gauge.rowsPerCm
}

object Amigurumi : Pattern {
    override val id = "crochet_amigurumi"
    override val craft = Craft.CROCHET
    override val title = "Амигуруми"
    override val hint = "Шар, цилиндр, конус, овал по спирали"
    override val intro = "Игрушечные формы вяжут плотно, по спирали, столбиками без накида. Из шара, цилиндра, " +
        "конуса и овала собираются головы, туловища, лапки и носы. Понадобятся крючок на 1–2 размера меньше " +
        "обычного для пряжи, маркер, набивка и толстая игла."

    const val SHAPE = "shape"
    const val DIAM = "diam"
    const val HEIGHT = "height"
    const val LID = "lid"

    override val inputs = Inputs.crochetGauge("столбиками без накида") + listOf(
        ChoiceInput(
            SHAPE, "Фигура", "Какая фигура", AmiShape.entries.map { Option(it.name, it.title) }, AmiShape.BALL.name,
            hint = "Шар — голова, мячик. Цилиндр — туловище, стаканчик. Конус — нос, колпак, морковка. " +
                "Овал — яйцо, тело зверька.",
            terms = listOf("spiral"),
        ),
        NumberInput(
            DIAM, "Размер", "Диаметр (ширина)", "см", 2.0..40.0,
            missing = "Введите диаметр фигуры в самом широком месте.",
            outOfRange = "Диаметр от 2 до 40 см. Для больших игрушек вяжите части отдельно.",
            hint = "Для овала — его ширина; толщина овала равна ширине, а длина задаётся высотой.",
        ),
        NumberInput(
            HEIGHT, "Размер", "Высота (длина)", "см", 2.0..60.0,
            missing = "Введите высоту фигуры.",
            outOfRange = "Высота от 2 до 60 см.",
            hint = "Для овала это длина.",
            showIf = ShowIf(SHAPE, AmiShape.CYLINDER.name, AmiShape.CONE.name, AmiShape.OVAL.name),
        ),
        ChoiceInput(
            LID, "Размер", "Верх цилиндра",
            listOf(Option("closed", "Закрыть крышкой"), Option("open", "Оставить открытым")), "closed",
            hint = "Открытый цилиндр подходит для стаканчика или корзинки.",
            showIf = ShowIf(SHAPE, AmiShape.CYLINDER.name),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "14", Inputs.ROWS to "16", SHAPE to AmiShape.BALL.name,
        DIAM to "10",
    )

    override val presetsLabel = "Подставить готовую фигуру"
    override val presets = listOf(
        Preset("Мячик 10 см", mapOf(SHAPE to AmiShape.BALL.name, DIAM to "10")),
        Preset("Голова 8 см", mapOf(SHAPE to AmiShape.BALL.name, DIAM to "8")),
        Preset("Стаканчик 6×8 см", mapOf(SHAPE to AmiShape.CYLINDER.name, DIAM to "6", HEIGHT to "8", LID to "open")),
        Preset("Туловище 7×10 см", mapOf(SHAPE to AmiShape.CYLINDER.name, DIAM to "7", HEIGHT to "10", LID to "closed")),
        Preset("Морковка 4×10 см", mapOf(SHAPE to AmiShape.CONE.name, DIAM to "4", HEIGHT to "10")),
        Preset("Яйцо 6×9 см", mapOf(SHAPE to AmiShape.OVAL.name, DIAM to "6", HEIGHT to "9")),
    )

    override fun compute(v: Values): Calc<PatternResult> {
        val shape = AmiShape.valueOf(v.choice(SHAPE))
        val diam = v.num(DIAM)
        val input = AmiInput(
            v.gauge(), shape, diam,
            if (shape == AmiShape.BALL) diam else v.num(HEIGHT),
            shape != AmiShape.CYLINDER || v.choice(LID) == "closed",
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    fun plan(i: AmiInput): Calc<AmiPlan> {
        val g = i.gauge
        val w = 1 / g.stitchesPerCm
        val h = 1 / g.rowsPerCm
        // В самом широком круге петель кратно 6: 6 в первом круге и по 6 в каждом следующем.
        val m = (PI * i.diamCm * g.stitchesPerCm / 6).roundToInt()
        if (m < 2) {
            return invalid(
                DIAM,
                "При такой плотности по окружности выходит меньше 12 петель — фигура слишком мала. " +
                    "Увеличьте диаметр или возьмите пряжу потоньше.",
            )
        }
        val dA = 6 * m * w / PI
        val rowsForDiam = max(1, (dA * g.rowsPerCm).roundToInt())

        return when (i.shape) {
            AmiShape.BALL, AmiShape.OVAL -> {
                val oval = i.shape == AmiShape.OVAL
                var a = 0
                if (oval) {
                    a = ((i.heightCm - dA) / w).roundToInt()
                    if (a < 1) {
                        return invalid(
                            HEIGHT,
                            "Овал должен быть длиннее, чем шире. Сделайте длину не меньше ${fmtCm(dA + w)} см " +
                                "(ширина вышла ${fmtCm(dA)} см) или выберите шар.",
                        )
                    }
                }
                // Высота ≈ ширине: круги прибавок + прямые + круги убавок.
                val s = max(0, rowsForDiam - (2 * m - 1))
                val b = RoundBuilder(a, 6, "сбн", if (oval) ovalStartText(a) else "6 сбн в кольцо амигуруми")
                b.ring()
                repeat(m - 1) { b.inc() }
                repeat(s) { b.straight() }
                repeat(m - 1) { b.dec() }
                Calc.Ok(AmiPlan(i, b.rounds, m, a, s, dA, b.rounds.size * h, if (oval) dA + a * w else dA))
            }

            AmiShape.CYLINDER -> {
                val s = (i.heightCm * g.rowsPerCm).roundToInt()
                if (s < 1) return invalid(HEIGHT, "Стенка цилиндра ниже одного круга. Увеличьте высоту.")
                val b = RoundBuilder(0, 6, "сбн", "6 сбн в кольцо амигуруми")
                b.ring()
                repeat(m - 1) { b.inc() }
                repeat(s) { b.straight() }
                if (i.lid) repeat(m - 1) { b.dec() }
                Calc.Ok(AmiPlan(i, b.rounds, m, 0, s, dA, s * h, dA))
            }

            AmiShape.CONE -> {
                val t = (i.heightCm * g.rowsPerCm).roundToInt()
                // Ниже ~1,5·m кругов конус выходит почти плоским диском, а не конусом.
                val minT = Math.ceil(1.5 * m).toInt()
                if (t < minT) {
                    return invalid(
                        HEIGHT,
                        "Для такой ширины получился бы почти плоский диск, а не конус: нужно не меньше " +
                            "${roundsWord(minT)} (около ${fmtCm(minT * h)} см). Увеличьте высоту или уменьшите диаметр.",
                    )
                }
                val b = RoundBuilder(0, 6, "сбн", "6 сбн в кольцо амигуруми")
                b.ring()
                // Размер растёт равномерно от вершины: в круге j должно быть около m·j/t шестёрок.
                for (j in 2..t) {
                    val target = max(1, (m * j / t.toDouble()).roundToInt())
                    if (target > b.perSeg) b.inc() else b.straight()
                }
                Calc.Ok(AmiPlan(i, b.rounds, m, 0, t - m, dA, t * h, dA))
            }
        }
    }

    private fun ovalStartText(a: Int) =
        "наберите ${a + 3} в. п.; 3 сбн во 2-ю в. п. от крючка, по 1 сбн в каждую из следующих $a в. п., " +
            "3 сбн в последнюю; затем по другой стороне цепочки (под нижние нити в. п.) по 1 сбн в каждую из $a в. п."

    fun result(p: AmiPlan): PatternResult {
        val i = p.input
        val rounds = p.rounds
        val maxStitches = rounds.maxOf { it.stitches }
        val headline = when (i.shape) {
            AmiShape.BALL -> "Шар Ø ${fmtCm(p.diamCm)} см: ${roundsWord(rounds.size)}"
            AmiShape.CYLINDER -> "Цилиндр Ø ${fmtCm(p.diamCm)} см, высота ${fmtCm(p.heightCm)} см: ${roundsWord(rounds.size)}"
            AmiShape.CONE -> "Конус Ø ${fmtCm(p.diamCm)} см, высота ${fmtCm(p.heightCm)} см: ${roundsWord(rounds.size)}"
            AmiShape.OVAL -> "Овал ${fmtCm(p.lengthCm)}×${fmtCm(p.diamCm)} см: ${roundsWord(rounds.size)}"
        }
        val start = if (i.shape == AmiShape.OVAL) "цепочка из ${p.side + 3} в. п." else "кольцо амигуруми, 6 сбн"
        val summary = "Начало — $start; больше всего петель в круге — $maxStitches; " +
            "всего ${p.totalStitches} ${plural(p.totalStitches, "петля", "петли", "петель")}."

        val notes = buildList {
            if (abs(p.diamCm - i.diamCm) > 0.3) {
                add("Петель в круге кратно 6, поэтому диаметр вышел ${fmtCm(p.diamCm)} см (вы просили ${fmtCm(i.diamCm)} см).")
            }
            if (i.shape == AmiShape.BALL || i.shape == AmiShape.OVAL) {
                if (p.straightRounds == 0) {
                    add("При такой плотности фигура чуть вытянется вверх: прямых кругов нет, прибавки сразу идут на убавки.")
                } else if (abs(p.heightCm - p.diamCm) > 0.15 * p.diamCm) {
                    add("Высота получилась ${fmtCm(p.heightCm)} см при ширине ${fmtCm(p.diamCm)} см: так выходит из-за плотности образца.")
                }
            }
            if (i.shape == AmiShape.OVAL && abs(p.lengthCm - i.heightCm) > 0.3) {
                add("Длина овала после округления до целых петель вышла ${fmtCm(p.lengthCm)} см (вы просили ${fmtCm(i.heightCm)} см).")
            }
            if (i.shape == AmiShape.CONE) {
                add("Основание конуса открыто: набейте и пришейте круг такого же диаметра или стяните край.")
            }
            if (i.shape == AmiShape.CYLINDER && !i.lid) {
                add("Верх остаётся открытым: последний круг закройте соединительным столбиком и спрячьте нить.")
            }
        }

        return PatternResult(
            headline = headline,
            summary = summary,
            steps = steps(p),
            schematics = schematics(p),
            tables = listOf(table(p)),
            fabricAreaCm2 = p.stitchAreaCm2,
            notes = notes,
        )
    }

    private fun table(p: AmiPlan): RowTable = RowTable(
        title = "Круги по порядку",
        note = "Круги с прибавками и убавками выделены. Вяжите по спирали, в конце каждого круга проверяйте число петель.",
        columns = listOf("Круг", "Что вязать", "Петель"),
        rows = p.rounds.map {
            TableRow(
                listOf("${it.number}", it.text, "${it.stitches}"),
                highlight = it.kind == RoundKind.INC || it.kind == RoundKind.DEC,
                row = it.number,
            )
        },
    )

    private fun steps(p: AmiPlan): List<Step> {
        val i = p.input
        val rounds = p.rounds
        val oval = i.shape == AmiShape.OVAL
        val out = mutableListOf<Step>()
        out += Step(
            "Подготовка",
            "Возьмите крючок на 1–2 размера меньше, чем советует пряжа: ткань должна быть плотной, чтобы набивка не " +
                "просвечивала. Все круги вяжите по спирали, не замыкая. Отметьте маркером первую петлю круга и " +
                "переносите маркер вверх каждый круг. Крючок вводите под обе верхние нити петли предыдущего круга. " +
                "В конце каждого круга считайте петли и сверяйтесь с таблицей.",
            listOf("spiral", "marker", "sc"),
        )
        out += if (oval) {
            Step(
                "Круг 1: овальное начало",
                "Наберите ${p.side + 3} в. п. Свяжите ${rounds.first().stitches} сбн: 3 сбн во 2-ю в. п. от крючка, " +
                    "затем по 1 сбн в каждую из следующих ${p.side} в. п., 3 сбн в последнюю в. п. " +
                    "Разверните цепочку и вяжите по другой её стороне, под нижние нити в. п. (работу не переворачивайте): " +
                    "по 1 сбн в каждую из ${p.side} в. п. " +
                    "Получится овал: с каждого конца по 3 сбн, с каждой стороны по ${p.side}. Отметьте маркером первый сбн.",
                listOf("oval_start", "ch", "sc"),
            )
        } else {
            Step(
                "Круг 1: кольцо амигуруми",
                "Сделайте кольцо амигуруми и свяжите в него 6 сбн. Потяните за хвостик, чтобы затянуть кольцо. " +
                    "Отметьте маркером первый сбн. Петель: 6.",
                listOf("magic_ring", "sc"),
            )
        }

        val incs = rounds.filter { it.kind == RoundKind.INC }
        if (i.shape == AmiShape.CONE) {
            out += Step(
                roundsRange(2, rounds.size) + ": конус растёт",
                "Конус растёт равномерно. В одних кругах прибавляйте по 6 петель (в таблице они выделены: " +
                    "«приб»), в других вяжите прямо — так склон ровный, без ступенек. Всего ${roundsWord(incs.size)} " +
                    "с прибавками и ${rounds.size - 1 - incs.size} прямых. Прибавки каждый раз в новом месте, " +
                    "не над прежними. В последнем круге ${rounds.last().stitches} петель.",
                listOf("inc", "inc_abbr", "sc", "stagger"),
            )
        } else {
            if (incs.isNotEmpty()) {
                val a = incs.first().number
                val b = incs.last().number
                val ex = incs.firstOrNull { it.number >= 4 }
                val rule = if (oval) {
                    "на 6 петель больше: по 3 прибавки с каждого конца овала, стороны вяжите прямо"
                } else {
                    "ровно на 6 петель больше, чем в предыдущем"
                }
                out += Step(
                    roundsRange(a, b) + if (i.shape == AmiShape.CYLINDER) ": дно" else ": прибавки",
                    "В каждом круге $rule: " +
                        (if (a == b) "в круге $a — ${incs.first().stitches} петель. " else "в круге $a — ${incs.first().stitches}, в круге $b — ${incs.last().stitches}. ") +
                        "Прибавки соседних кругов стоят в разных местах: их место сдвигается, поэтому фигура круглая, " +
                        "а не шестигранная. " + (ex?.let { "Например, круг ${it.number}: ${it.text}. " } ?: "") +
                        "Раскладка каждого круга — в таблице.",
                    listOf("inc", "inc_abbr", "stagger"),
                )
            }
            val straights = rounds.filter { it.kind == RoundKind.STRAIGHT }
            if (straights.isNotEmpty()) {
                val txt = if (i.shape == AmiShape.CYLINDER) {
                    "Это стенка цилиндра: по ${straights.first().stitches} сбн в каждом круге, без прибавок. " +
                        "Первый круг стенки вяжите за заднюю стенку петли: получится чёткий край дна. " +
                        "Свяжите ${roundsWord(straights.size)} (высота около ${fmtCm(p.heightCm)} см)."
                } else {
                    "Самое широкое место: по ${straights.first().stitches} сбн в каждом круге, без прибавок."
                }
                out += Step(
                    roundsRange(straights.first().number, straights.last().number) + ": прямые круги", txt,
                    if (i.shape == AmiShape.CYLINDER) listOf("sc", "back_loop") else listOf("sc"),
                )
            }
            val decs = rounds.filter { it.kind == RoundKind.DEC }
            if (decs.isNotEmpty()) {
                out += Step(
                    roundsRange(decs.first().number, decs.last().number) + ": убавки",
                    "Теперь всё наоборот: в каждом круге на 6 петель меньше (${if (oval) "по 3 убавки с каждого конца" else "6 убавок"}), " +
                        "от ${decs.first().stitches} до ${decs.last().stitches}. Убавки тоже сдвигайте. " +
                        (if (oval) "Пришивать детали и набивать нужно, пока в отверстие ещё проходит рука (следующие шаги). "
                            else "Когда останется 12–18 петель, пришейте детали и набейте фигуру (следующие шаги). "),
                    listOf("dec", "dec_abbr", "stagger"),
                )
            }
        }

        out += Step(
            "Глазки и носик",
            "Пришивайте глазки, носик и другие детали до набивки и закрытия, пока есть доступ внутрь. " +
                "Для ребёнка до 3 лет делайте их вышитыми или вязаными: пластиковые глазки (даже на заглушке) могут оторваться. " +
                "Если вы всё же пришиваете жёсткие детали, закрепляйте их заглушкой изнутри и проверяйте, что они держатся крепко. " +
                "Набивка — плотная и без комков. Все швы делайте крепкими, нити прячьте внутрь, булавки внутри не оставляйте.",
        )
        val closes = i.shape != AmiShape.CYLINDER || i.lid
        out += if (i.shape == AmiShape.CONE) {
            Step(
                "Набивка и основание",
                "Набейте конус плотно, начиная с вершины, — маленькие кусочки набивки лучше, чем один большой ком. " +
                    "Последний круг закройте соединительным столбиком. Отрежьте нить с запасом 20 см. Чтобы закрыть основание, " +
                    "пришейте круг того же диаметра или стяните край нитью, как кошелёк. Круг для основания свяжите как дно " +
                    "цилиндра: кольцо амигуруми и ${rounds.maxOf { it.perSeg }} кругов с прибавками (6, 12, … ${rounds.last().stitches} петель). " +
                    "Нить спрячьте внутрь.",
                listOf("stuffing", "slst", "amigurumi_close"),
            )
        } else if (!closes) {
            Step(
                "Закончите край",
                "Последний круг завершите соединительным столбиком в следующую петлю. Отрежьте нить 10 см, " +
                    "протяните через петлю и спрячьте внутрь. Стаканчик готов; набивка не нужна.",
                listOf("slst"),
            )
        } else if (oval) {
            val n = rounds.last().stitches
            Step(
                "Набивка и закрытие",
                "Набейте овал плотно, особенно по концам; набивку добавляйте небольшими кусочками. Потом сложите " +
                    "отверстие пополам ($n петель — по ${n / 2} на сторону) и свяжите края соединительными " +
                    "столбиками либо сшейте их иглой. Нить спрячьте внутрь.",
                listOf("stuffing", "slst", "amigurumi_close"),
            )
        } else {
            Step(
                "Набивка и закрытие",
                "Набейте фигуру плотно (если ещё не набили, делайте это, пока в круге 12–18 петель): маленькими кусочками, дойдя набивкой " +
                    "до самых краёв. После последнего круга (6 петель) отрежьте нить 15–20 см, вденьте в иглу, " +
                    "проденьте её по передним половинкам всех 6 петель, затяните и закрепите узелком. Нить спрячьте внутрь.",
                listOf("stuffing", "amigurumi_close", "dec"),
            )
        }
        return out
    }

    // ───────────── выкройки (в см) ─────────────

    private fun schematics(p: AmiPlan): List<Schematic> {
        val g = p.gauge
        val w = 1 / g.stitchesPerCm
        val h = 1 / g.rowsPerCm
        val rounds = p.rounds
        fun radius(r: AmiRound) = (r.stitches - 2 * p.side) * w / (2 * PI)
        val maxR = rounds.maxOf { radius(it) }
        val n = rounds.size
        val top = n * h

        val outline: List<Pt>
        val height: Double
        when (p.input.shape) {
            AmiShape.CYLINDER -> {
                outline = rect(0.0, 0.0, 2 * maxR, p.heightCm)
                height = p.heightCm
            }

            AmiShape.CONE -> {
                // Вершина сверху: круг 1 — самый верхний.
                val ys = List(n) { (n - it - 0.5) * h }
                outline = listOf(Pt(maxR, top)) +
                    List(n) { Pt(maxR - radius(rounds[it]), ys[it]) } +
                    List(n) { n - 1 - it }.map { Pt(maxR + radius(rounds[it]), ys[it]) }
                height = top
            }

            else -> {
                val ys = List(n) { (it + 0.5) * h }
                outline = listOf(Pt(maxR, 0.0)) +
                    List(n) { Pt(maxR - radius(rounds[it]), ys[it]) } +
                    listOf(Pt(maxR, top)) +
                    List(n) { n - 1 - it }.map { Pt(maxR + radius(rounds[it]), ys[it]) }
                height = top
            }
        }
        val list = mutableListOf(
            Schematic(
                if (p.input.shape == AmiShape.OVAL) "Вид сбоку (сечение)" else "Профиль фигуры",
                listOf(Region(outline)),
                dims = listOf(
                    Dim("Ø ${fmtCm(p.diamCm)} см", 0.0, 2 * maxR, Axis.WIDTH),
                    Dim("${fmtCm(height)} см", 0.0, height, Axis.HEIGHT),
                ),
                caption = "Многоугольник по настоящим кругам: каждая вершина — один круг.",
            )
        )
        if (p.input.shape == AmiShape.OVAL) {
            val r = p.diamCm / 2
            val cap = 16
            val left = List(cap + 1) { k -> val a = PI / 2 + PI * k / cap; Pt(r + r * cos(a), r + r * sin(a)) }
            val right = List(cap + 1) { k -> val a = -PI / 2 + PI * k / cap; Pt(r + p.side * w + r * cos(a), r + r * sin(a)) }
            list += Schematic(
                "Вид сверху",
                listOf(Region(left + right)),
                dims = listOf(
                    Dim("${fmtCm(p.lengthCm)} см", 0.0, p.lengthCm, Axis.WIDTH),
                    Dim("${fmtCm(p.diamCm)} см", 0.0, p.diamCm, Axis.HEIGHT),
                ),
            )
        }
        return list
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val AMIGURUMI_TERMS: List<Term> = listOf(
    Term(
        "stuffing", "Набивка",
        "Мягкое волокно для игрушек (синтепух или похожий материал). Набивают порциями, маленькими кусочками, " +
            "проталкивая их к краям палочкой или тупым концом крючка. Плотная набивка держит форму, а вязаное " +
            "полотно не должно просвечивать между петлями."
    ),
    Term(
        "amigurumi_close", "Закрытие фигуры",
        "Когда осталось 6 петель, отрежьте нить с запасом 15–20 см и вденьте её в иглу. Проденьте иглу по " +
            "передним половинкам оставшихся петель по кругу, затяните — отверстие закроется. Сделайте узелок у " +
            "самого полотна, проколите иглой фигуру и выведите нить в другом месте. Отрежьте у самой ткани — " +
            "конец спрячется внутри."
    ),
    Term(
        "oval_start", "Овальное начало",
        "Вместо кольца набирают цепочку из воздушных петель и вяжут вокруг неё: сначала по одной стороне, " +
            "на конце три столбика в одну петлю, потом по другой стороне. Получается узкий овал, который " +
            "дальше растёт прибавками только на концах."
    ),
    Term(
        "inc_abbr", "«приб» в таблице",
        "«Приб» — прибавка: в одну петлю предыдущего круга вяжут два сбн, и петель становится на одну больше. " +
            "Запись «(1 сбн, приб) × 6» значит: 1 сбн, потом прибавка — и так 6 раз по кругу."
    ),
    Term(
        "dec_abbr", "«убав» в таблице",
        "«Убав» — убавка: два сбн провязывают вместе, и петель становится на одну меньше. " +
            "Запись «(2 сбн, убав) × 6» значит: 2 сбн, потом убавка — и так 6 раз по кругу."
    ),
    Term(
        "back_loop", "За заднюю стенку петли",
        "Крючок вводят не под обе верхние нити петли, а только под дальнюю от вас. Ближняя нить остаётся лежать " +
            "на поверхности и образует ровный валик. Так вяжут первый круг стенки, чтобы край дна был чётким."
    ),
    Term(
        "stagger", "Сдвиг прибавок",
        "Если прибавлять в одном и том же месте каждый круг, прибавки встают друг над другом, и фигура " +
            "становится шестигранной. Поэтому в каждом следующем круге прибавки (и убавки) делают в другом " +
            "месте — в таблице это уже посчитано. Следите, чтобы число петель в круге совпадало с таблицей."
    ),
)
