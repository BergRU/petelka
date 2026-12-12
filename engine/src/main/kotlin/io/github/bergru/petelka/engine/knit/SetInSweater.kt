// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.GENERAL_ERROR
import io.github.bergru.petelka.engine.Gauge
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
import io.github.bergru.petelka.engine.rect
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.splitEvenly
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Свитер со втачным рукавом. Все детали вяжутся поворотными рядами снизу вверх.
 *
 * Договорённости расчёта (общие для спинки, переда и рукава):
 *  - Ряд 1 — первый ряд после набора, он с лицевой стороны. Лицевые ряды нечётные, изнаночные чётные.
 *  - Число петель в каждой детали нечётное: резинка 1×1 в таком наборе с обоих краёв начинается и
 *    кончается лицевой петлёй, а плечи и горловина делятся поровну.
 *  - Число рядов в резинке, до проймы и всего — чётное: пройма и окат всегда начинаются с лицевого ряда.
 *
 * Пройма (на спинке и переде одинаковая): в начале двух рядов закрывают по B петель («полочка»), затем D раз
 * убавляют по петле с каждого края через ряд. Всего с каждого края уходит A = B + D петель,
 * и A = (ширина детали − ширина плеч) / 2, то есть после проймы остаётся ровно ширина плеч.
 * Длина линии проймы одной детали (см), по ломаной краю:
 *     L = B/п + 2/р + D·√((1/п)² + (2/р)²) + (H − 2m − 2 − 2D)/р,
 * где п и р — петель и рядов в 1 см, H — число рядов проймы, m — число ступеней скоса плеча (линия проймы кончается
 * во внешнем углу плеча, скос к ней не относится). Вся пройма по кругу = спинка + перед = 2L.
 *
 * Окат рукава строится так, чтобы линия оката (две стороны + закрытая верхушка) равнялась 2L плюс небольшой
 * запас на посадку CAP_EASE_CM. Верх оката начинается с такой же «полочки» из B петель, затем идут убавки трёх видов:
 *   «1 через ряд» (шаг 2 ряда), «1 через 3 ряда»-подобные «1 каждые 4 ряда» (пологий участок) и
 *   «по 2 петли» в начале каждого ряда (крутые участки у подмышки и у верхушки, как в классическом окате).
 * Длина рукава — от манжеты до подмышки (начала оката); окат добавляется сверху. Высота оката при близкой длине
 * линии берётся ближайшей к 2/3 глубины проймы. Их число подбирается перебором так, чтобы длина
 *   линии оката была как можно ближе к цели; высота оката получается следствием, а не задаётся.
 * Тот же приём описан в любых учебниках по конструированию трикотажа; цифры и тексты здесь свои.
 */

/** Свободное облегание уже есть в BodySizes ([Ease]); здесь только скос плеча. */
enum class ShoulderShape(val title: String) {
    SLOPE("Со скосом"),
    STRAIGHT("Прямые"),
}

/** Одна мерка: поля формы, нужные только этому изделию. */
data class SetInInput(
    val gauge: Gauge,
    val chestCm: Double,
    val ease: Ease,
    val lengthCm: Double,
    val armholeCm: Double,
    val shoulderCm: Double,
    val neckWidthCm: Double,
    val neckDepthCm: Double,
    val sleeveCm: Double,
    val bicepsCm: Double,
    val wristCm: Double,
    val ribCm: Double,
    val shoulderShape: ShoulderShape = ShoulderShape.SLOPE,
)

/** Горловина: закрытая середина и убавки по краям. */
data class NeckPlan(
    val startRow: Int,
    val rows: Int,
    val centerBindOff: Int,
    val decreases: Int,
    val decRows: List<Int>,
)

/** Спинка и перед: у них одна ширина, одна пройма и одни плечи, отличается только горловина. */
data class BodyPlan(
    val castOn: Int,
    val ribRows: Int,
    val totalRows: Int,
    val armStart: Int,
    val armRows: Int,
    /** A: сколько петель уходит с каждого края в пройме (закрытие + убавки). */
    val armholeTotal: Int,
    /** B: закрытие в начале проймы. */
    val shelf: Int,
    /** D: убавки через ряд после закрытия. */
    val armDecreases: Int,
    val armDecRows: List<Int>,
    /** Петель после проймы (ширина плеч). */
    val topStitches: Int,
    val neckStitches: Int,
    val shoulderStitches: Int,
    val front: NeckPlan,
    val back: NeckPlan,
    /** Скос плеча: сколько петель закрывать за раз (последний шаг — все оставшиеся в ряду после последнего). Одно значение — прямое плечо. */
    val slopeSteps: List<Int>,
    /** Ряды, в которых закрывают шаги скоса у правого плеча (у левого — следующий ряд). Последний шаг — ряд totalRows + 1. */
    val slopeRows: List<Int>,
    /** Длина линии проймы одной детали, см. */
    val armholeEdgeCm: Double,
) {
    val finalBindOffRow: Int get() = totalRows + 1
}

enum class CapKind(val stitches: Int, val gap: Int) {
    ONE_EVERY_2(1, 2),
    ONE_EVERY_4(1, 4),
    TWO_EVERY_2(2, 2),
}

data class CapStep(val kind: CapKind, val row: Int)

data class SleevePlan(
    val castOn: Int,
    val ribRows: Int,
    val totalRows: Int,
    val bicepsStitches: Int,
    val increases: Int,
    val incRows: List<Int>,
    val capStart: Int,
    val shelf: Int,
    val capSteps: List<CapStep>,
    val topStitches: Int,
    val capRows: Int,
    val capLineCm: Double,
    val capTargetCm: Double,
)

data class SetInPlan(val input: SetInInput, val body: BodyPlan, val sleeve: SleevePlan) {
    /** Пройма по кругу (спинка + перед), см. */
    val armholeLoopCm: Double get() = 2 * body.armholeEdgeCm
}

object SetInSweater : Pattern {
    override val id = "knit_set_in"
    override val craft = Craft.KNIT
    override val title = "Свитер со втачным рукавом"
    override val hint = "Детали по выкройке, шов «матрац»"
    override val ready = true
    override val intro = "Спинка, перед и два рукава вяжутся отдельно, туда и обратно, и сшиваются. " +
        "Нужны прямые спицы (или круговые — на них тоже вяжут туда и обратно) и иголка для сшивания. " +
        "Рукав вшивается в пройму, поэтому пройма и окат рукава рассчитаны так, чтобы подходить друг к другу по длине."

    /** Запас по длине оката над длиной проймы, чтобы рукав сел без стягивания. */
    const val CAP_EASE_CM = 1.5

    /** Запас по запястью к мерке: резинка манжеты тянется, но руке нужно пройти. */
    const val WRIST_EASE_CM = 2.0

    /** Ширина закрытой верхушки оката, см. */
    private const val CAP_TOP_CM = 4.0

    /** Высота скоса плеча, см. */
    private const val SLOPE_CM = 2.5

    /** Классическая высота оката: доля глубины проймы. */
    private const val CAP_HEIGHT_SHARE = 0.67

    /** Глубина выреза спинки, см. */
    private const val BACK_NECK_CM = 2.5

    /** Минимум ткани на каждом плече у горловины, см. */
    private const val MIN_SHOULDER_CM = 3.0

    const val NECK_DEPTH = "neck_d"
    const val RIB = "rib"
    const val SLOPE = "slope"

    override val inputs: List<InputSpec> = Inputs.knitGauge("лицевой гладью") + listOf(
        SweaterInputs.chest(),
        SweaterInputs.ease(),
        SweaterInputs.length(),
        SweaterInputs.armhole(),
        SweaterInputs.shoulder(),
        SweaterInputs.neckWidth(),
        NumberInput(
            NECK_DEPTH, SweaterFields.SECTION, "Глубина горловины переда", "см", 3.0..20.0,
            missing = "Введите глубину горловины спереди.",
            outOfRange = "Глубина горловины переда обычно от 3 до 20 см.",
            hint = "От линии плеча вниз до самой нижней точки выреза. Для круглой горловины — около половины её ширины.",
        ),
        SweaterInputs.sleeve(),
        SweaterInputs.biceps(),
        SweaterInputs.wrist(),
        NumberInput(
            RIB, SweaterFields.SECTION, "Высота резинок", "см", 1.0..15.0,
            missing = "Введите высоту резинки внизу и на манжетах.",
            outOfRange = "Резинка обычно от 1 до 15 см.",
            hint = "Одна высота для низа спинки, переда и манжет.",
            terms = listOf("rib1"),
        ),
        ChoiceInput(
            SLOPE, "Фасон", "Плечи", ShoulderShape.entries.map { Option(it.name, it.title) }, ShoulderShape.SLOPE.name,
            hint = "Скос делает плечо чуть ниже у проймы, как у настоящей фигуры; прямое плечо проще.",
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "20", Inputs.ROWS to "28",
        SweaterFields.CHEST to "96", SweaterFields.EASE to Ease.STRAIGHT.name, SweaterFields.LENGTH to "61",
        SweaterFields.ARMHOLE to "21", SweaterFields.SHOULDER to "38", SweaterFields.NECK_WIDTH to "17",
        NECK_DEPTH to "7", SweaterFields.SLEEVE to "44", SweaterFields.BICEPS to "29",
        SweaterFields.WRIST to "16", RIB to "6", SLOPE to ShoulderShape.SLOPE.name,
    )

    override val presetsLabel = "Подставить размер"
    override val presets: List<Preset> = bodyPresets(
        setOf(
            SweaterFields.CHEST, SweaterFields.LENGTH, SweaterFields.ARMHOLE, SweaterFields.NECK_WIDTH,
            SweaterFields.SLEEVE, SweaterFields.BICEPS, SweaterFields.WRIST, SweaterFields.SHOULDER,
        )
    ).zip(BODY_SIZES).map { (p, s) ->
        // Глубина горловины и резинка в таблице размеров не заданы: берём типовые от ширины горловины и роста.
        val depth = (s.neckWidthCm * 0.45 * 2).roundToInt() / 2.0
        val rib = if (s.chestCm < 70) 4.0 else 6.0
        Preset(p.title, p.values + mapOf(NECK_DEPTH to fmtCm(depth), RIB to fmtCm(rib)))
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = SetInInput(
            gauge = v.gauge(),
            chestCm = v.num(SweaterFields.CHEST),
            ease = Ease.valueOf(v.choice(SweaterFields.EASE)),
            lengthCm = v.num(SweaterFields.LENGTH),
            armholeCm = v.num(SweaterFields.ARMHOLE),
            shoulderCm = v.num(SweaterFields.SHOULDER),
            neckWidthCm = v.num(SweaterFields.NECK_WIDTH),
            neckDepthCm = v.num(NECK_DEPTH),
            sleeveCm = v.num(SweaterFields.SLEEVE),
            bicepsCm = v.num(SweaterFields.BICEPS),
            wristCm = v.num(SweaterFields.WRIST),
            ribCm = v.num(RIB),
            shoulderShape = ShoulderShape.valueOf(v.choice(SLOPE)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    // ───────────────────────────── расчёт ─────────────────────────────

    /** Ближайшее нечётное число, не меньше 1. */
    internal fun oddNear(x: Double): Int = max(1, 2 * ((x - 1) / 2).roundToInt() + 1)

    /** Ближайшее чётное число, не меньше 2. */
    internal fun evenNear(x: Double): Int = max(2, 2 * (x / 2).roundToInt())

    fun plan(input: SetInInput): Calc<SetInPlan> {
        val body = bodyPlan(input)
        if (body is Calc.Invalid) return body
        body as Calc.Ok
        val sleeve = sleevePlan(input, body.value)
        if (sleeve is Calc.Invalid) return sleeve
        sleeve as Calc.Ok
        return Calc.Ok(SetInPlan(input, body.value, sleeve.value))
    }

    private fun bodyPlan(i: SetInInput): Calc<BodyPlan> {
        val g = i.gauge
        val sc = g.stitchesPerCm
        val rc = g.rowsPerCm

        val widthCm = (i.chestCm + i.ease.chestEaseCm(i.chestCm)) / 2
        val n = oddNear(widthCm * sc)
        val wt = oddNear(i.shoulderCm * sc)
        val a = (n - wt) / 2
        if (a < 1) {
            return invalid(
                SweaterFields.SHOULDER,
                "Плечи (${fmtCm(i.shoulderCm)} см) получаются не уже спинки (${fmtCm(widthCm)} см по груди). " +
                    "Проверьте ширину плеч или выберите более свободный фасон.",
            )
        }

        var k = max(5, oddNear(i.neckWidthCm * sc))
        if (k % 2 == 0) k += 1
        val s = (wt - k) / 2
        val minS = max(2, ceil(MIN_SHOULDER_CM * sc).toInt())
        if (s < minS) {
            return invalid(
                SweaterFields.NECK_WIDTH,
                "Горловина шире плеч: на каждом плече должно остаться хотя бы ${fmtCm(MIN_SHOULDER_CM)} см, " +
                    "а останется ${fmtCm(s / sc)} см. Сделайте горловину уже или плечи шире.",
            )
        }

        val rr = evenNear(i.ribCm * rc)
        val total = evenNear(i.lengthCm * rc)
        val armR = evenNear(i.armholeCm * rc)
        if (armR < 12) {
            return invalid(
                SweaterFields.ARMHOLE,
                "При такой плотности пройма выходит всего в ${rowsWord(armR)} — это слишком мало для убавок. " +
                    "Увеличьте глубину проймы.",
            )
        }
        val armStart = total - armR + 1
        if (armStart - 1 - rr < 2) {
            return invalid(
                SweaterFields.LENGTH,
                "Длина изделия слишком мала: резинка (${fmtCm(i.ribCm)} см) и пройма (${fmtCm(i.armholeCm)} см) " +
                    "занимают почти всю длину. Увеличьте длину или уменьшите резинку.",
            )
        }

        // Скос плеча: сколько ступеней закрытия до конца. Ступени идут через ряд у края проймы.
        val slopeWanted = i.shoulderShape == ShoulderShape.SLOPE
        val m = if (!slopeWanted) 0 else min(((SLOPE_CM * rc) / 2).roundToInt().coerceIn(1, 3), s / 2 - 1).coerceAtLeast(0)
        val slopeSteps = splitEvenly(s, m + 1)
        val slopeRows = List(m) { j -> total - 1 - 2 * (m - 1 - j) }

        val maxD = armR / 2 - m - 2
        val d = min(min((a * 0.6).roundToInt(), maxD), a - 1).coerceAtLeast(0)
        val b = a - d
        if (b / sc > 9.0) {
            return invalid(
                SweaterFields.ARMHOLE,
                "Пройма слишком мелкая для такой ширины спинки: пришлось бы закрывать сразу ${fmtCm(b / sc)} см. " +
                    "Сделайте пройму глубже или плечи шире.",
            )
        }
        val armDecRows = List(d) { armStart + 2 + 2 * it }
        // Линия проймы кончается во внешнем углу плеча: скос плеча (2m рядов) к проймовому шву не относится.
        val armEdge = b / sc + 2 / rc + d * hypot(1 / sc, 2 / rc) + (armR - 2 * m - 2 - 2 * d) / rc

        // Горловина переда.
        val nd = evenNear(i.neckDepthCm * rc)
        if (nd < 8 || nd > armR - 4) {
            return invalid(
                NECK_DEPTH,
                if (nd < 8) "Горловина получается всего в ${rowsWord(nd)} — это слишком мелко для убавок. Увеличьте глубину."
                else "Горловина переда (${fmtCm(i.neckDepthCm)} см) почти такая же глубокая, как пройма (${fmtCm(i.armholeCm)} см). " +
                    "Сделайте горловину мельче.",
            )
        }
        val dnF = min(min((k * 0.25).roundToInt(), (nd - 2) / 2), (k - 1) / 2).coerceAtLeast(1)
        val frontStart = total - nd + 1
        val front = NeckPlan(frontStart, nd, k - 2 * dnF, dnF, List(dnF) { frontStart + 2 + 2 * it })

        // Горловина спинки: неглубокая.
        val nb = max(8, evenNear(BACK_NECK_CM * rc))
        val db = if (k >= 9) 2 else 1
        val backStart = total - nb + 1
        val back = NeckPlan(backStart, nb, k - 2 * db, db, List(db) { backStart + 2 + 2 * it })

        return Calc.Ok(
            BodyPlan(
                castOn = n, ribRows = rr, totalRows = total, armStart = armStart, armRows = armR,
                armholeTotal = a, shelf = b, armDecreases = d, armDecRows = armDecRows,
                topStitches = wt, neckStitches = k, shoulderStitches = s,
                front = front, back = back, slopeSteps = slopeSteps, slopeRows = slopeRows,
                armholeEdgeCm = armEdge,
            )
        )
    }

    /** Длина одного бока оката: полочка, 2 ряда, убавки (с наклоном по шагу), последние ряды. */
    private fun capEdgeCm(shelf: Int, kinds: List<CapKind>, sc: Double, rc: Double): Double {
        var len = shelf / sc + 2 / rc
        kinds.forEachIndexed { idx, kind ->
            val dy = if (idx == kinds.lastIndex) (if (kind == CapKind.TWO_EVERY_2) 2 else 1) else kind.gap
            len += hypot(kind.stitches / sc, dy / rc)
        }
        return len
    }

    private fun capKinds(n2: Int, n4: Int, n22: Int): List<CapKind> {
        // Классический порядок: у подмышки и у верхушки круче (по 2 петли), посередине положе.
        val first = (n2 + 1) / 2
        val twoStart = (n22 + 1) / 2
        return List(twoStart) { CapKind.TWO_EVERY_2 } + List(first) { CapKind.ONE_EVERY_2 } +
            List(n4) { CapKind.ONE_EVERY_4 } + List(n2 - first) { CapKind.ONE_EVERY_2 } +
            List(n22 - twoStart) { CapKind.TWO_EVERY_2 }
    }

    private fun sleevePlan(i: SetInInput, body: BodyPlan): Calc<SleevePlan> {
        val g = i.gauge
        val sc = g.stitchesPerCm
        val rc = g.rowsPerCm

        val bicepsCm = i.bicepsCm + i.ease.sleeveEaseCm(i.bicepsCm)
        val wristCm = i.wristCm + WRIST_EASE_CM
        if (bicepsCm < wristCm) {
            return invalid(
                SweaterFields.BICEPS,
                "Обхват плеча (${fmtCm(i.bicepsCm)} см) меньше запястья (${fmtCm(i.wristCm)} см). " +
                    "Рукав должен расширяться к плечу: проверьте обе мерки.",
            )
        }
        val cw = oddNear(wristCm * sc)
        val bw = max(cw, oddNear(bicepsCm * sc))
        val incs = (bw - cw) / 2
        val shelf = body.shelf

        var tp = oddNear(CAP_TOP_CM * sc)
        var dc = (bw - 2 * shelf - tp) / 2
        if (dc < 1) {
            tp = 3
            dc = (bw - 2 * shelf - tp) / 2
        }
        if (dc < 1) {
            return invalid(
                SweaterFields.BICEPS,
                "Плечо рукава слишком узкое для такой проймы: после закрытия по ${fmtCm(shelf / sc)} см с каждой стороны " +
                    "на окат почти ничего не остаётся. Увеличьте обхват плеча или сделайте пройму уже (плечи шире).",
            )
        }

        val target = 2 * body.armholeEdgeCm + CAP_EASE_CM
        // Высота оката в классике около 2/3 глубины проймы; при близкой длине линии берём ближайшую к ней высоту.
        val ideal = CAP_HEIGHT_SHARE * body.armRows / rc
        data class Cand(val err: Double, val kinds: List<CapKind>, val line: Double, val hcErr: Double)
        val cands = ArrayList<Cand>()
        for (n22 in 0..dc / 2) for (n4 in 0..(dc - 2 * n22)) {
            val n2 = dc - 2 * n22 - n4
            val kinds = capKinds(n2, n4, n22)
            val line = 2 * capEdgeCm(shelf, kinds, sc, rc) + tp / sc
            val rows = 2 + kinds.dropLast(1).sumOf { it.gap } + 2
            cands += Cand(abs(line - target), kinds, line, abs(rows / rc - ideal))
        }
        val tight = max(1.5, 0.03 * target)
        val pool = cands.filter { it.err <= tight }
        val pick = if (pool.isNotEmpty()) pool.minWith(compareBy<Cand>({ it.hcErr }, { it.err })) else cands.minBy { it.err }
        val best = Triple(pick.err, pick.kinds, pick.line)
        val tolerance = max(3.0, 0.07 * target)
        if (best.first > tolerance) {
            return invalid(
                GENERAL_ERROR,
                "Не удаётся подогнать окат под пройму: линия оката выходит ${fmtCm(best.third)} см вместо " +
                    "${fmtCm(target)} см. Попробуйте изменить обхват плеча или глубину проймы.",
            )
        }

        val kinds = best.second
        val rel = ArrayList<Int>()
        var q = 2
        kinds.forEach { rel += q; q += it.gap }
        val capRows = rel.last() + 2

        val rr = evenNear(i.ribCm * rc)
        // Длина рукава — от манжеты до подмышки (начала оката); окат добавляется сверху.
        val sleeveRows = evenNear(i.sleeveCm * rc)
        val total = sleeveRows + capRows
        val capStart = sleeveRows + 1
        val avail = (capStart - rr - 1) / 2
        if (sleeveRows <= rr + 2 || avail < incs) {
            return invalid(
                SweaterFields.SLEEVE,
                "Рукав слишком короткий: после манжеты (${fmtCm(i.ribCm)} см) остаётся лишь ${max(0, avail)} лицевых рядов, " +
                    "а нужно прибавить $incs ${plural(incs, "раз", "раза", "раз")} с каждого края. " +
                    "Увеличьте длину рукава или уменьшите разницу между плечом и запястьем.",
            )
        }
        val incRows = List(incs) { idx -> rr + 1 + 2 * ((idx + 0.5) * avail / incs).toInt() }
        val steps = kinds.mapIndexed { idx, kind -> CapStep(kind, capStart + rel[idx]) }

        return Calc.Ok(
            SleevePlan(
                castOn = cw, ribRows = rr, totalRows = total, bicepsStitches = bw, increases = incs, incRows = incRows,
                capStart = capStart, shelf = shelf, capSteps = steps, topStitches = tp, capRows = capRows,
                capLineCm = best.third, capTargetCm = target,
            )
        )
    }

    // ───────────────────────────── результат ─────────────────────────────

    private data class Ev(val row: Int, val text: String, val delta: Int)

    private fun runs(rows: List<Int>): String =
        if (rows.size == 1) "ряд ${rows[0]}" else "ряды ${rows.first()}–${rows.last()}"

    fun result(p: SetInPlan): PatternResult {
        val b = p.body
        val sl = p.sleeve
        val g = p.input.gauge
        val frontTable = bodyTable(p, front = true)
        val backTable = bodyTable(p, front = false)
        val sleeveTable = sleeveTable(p)
        val back = schematicBody(p, front = false)
        val front = schematicBody(p, front = true)
        val sleeve = schematicSleeve(p)
        val area = area(back) + area(front) + 2 * area(sleeve)
        val notes = buildList {
            add(
                "Линия оката (${fmtCm(sl.capLineCm)} см) рассчитана по длине проймы (${fmtCm(p.armholeLoopCm)} см) " +
                    "с запасом ${fmtCm(CAP_EASE_CM)} см на посадку рукава."
            )
            if (sl.increases > 0 && (sl.capStart - sl.ribRows) / sl.increases < 4) {
                add("Прибавки на рукаве идут очень часто — рукав сильно расширяется. Если нужно спокойнее, увеличьте длину рукава.")
            }
        }
        return PatternResult(
            headline = "Наберите ${stitchesWord(b.castOn)} на спинку",
            summary = "Спинка и перед по ${b.castOn} п., каждый рукав — ${sl.castOn} п. Всего ${rowsWord(b.totalRows)} " +
                "в корпусе и ${rowsWord(sl.totalRows)} в рукаве; пройма ${fmtCm(p.armholeLoopCm)} см.",
            steps = describe(p),
            schematics = listOf(back, front, sleeve),
            tables = listOf(backTable, frontTable, sleeveTable),
            fabricAreaCm2 = area,
            notes = notes,
        )
    }

    private fun bodyEvents(p: SetInPlan, front: Boolean): List<Ev> {
        val b = p.body
        val neck = if (front) b.front else b.back
        return buildList {
            add(Ev(b.armStart, "Закрыть ${b.shelf} п. в начале ряда (пройма справа)", -b.shelf))
            add(Ev(b.armStart + 1, "Закрыть ${b.shelf} п. в начале ряда (пройма слева)", -b.shelf))
            b.armDecRows.forEach { add(Ev(it, "Убавка с обоих краёв (по 1 п.)", -2)) }
            add(Ev(neck.startRow, "Закрыть середину горловины: ${neck.centerBindOff} п.; дальше два плеча отдельно", -neck.centerBindOff))
            neck.decRows.forEach { add(Ev(it, "Убавка у горловины с каждой стороны (по 1 п.)", -2)) }
            b.slopeRows.forEachIndexed { j, r ->
                add(Ev(r, "Скос плеча: закрыть ${b.slopeSteps[j]} п. у правой проймы", -b.slopeSteps[j]))
                add(Ev(r + 1, "Скос плеча: закрыть ${b.slopeSteps[j]} п. у левой проймы", -b.slopeSteps[j]))
            }
        }
    }

    private fun bodyTable(p: SetInPlan, front: Boolean): RowTable {
        val b = p.body
        val ev = bodyEvents(p, front).groupBy { it.row }.toSortedMap()
        var count = b.castOn
        val rows = mutableListOf(
            TableRow(listOf("1–${b.ribRows}", "Резинка 1×1", "$count"), row = 1),
            TableRow(listOf("${b.ribRows + 1}–${b.armStart - 1}", "Лицевая гладь без убавок", "$count"), row = b.ribRows + 1),
        )
        for ((row, list) in ev) {
            count += list.sumOf { it.delta }
            rows += TableRow(listOf("$row", list.joinToString("; ") { it.text }, "$count"), highlight = true, row = row)
        }
        val last = b.finalBindOffRow
        rows += TableRow(
            listOf("$last", "Закрыть все оставшиеся петли плеч (по ${b.slopeSteps.last()} на каждом)", "0"),
            highlight = true, row = last,
        )
        return RowTable(
            title = if (front) "Перед по рядам" else "Спинка по рядам",
            note = "Нечётные ряды — с лицевой стороны. Последняя колонка — всего петель на спицах после ряда (после разделения на плечи — на обоих плечах вместе).",
            columns = listOf("Ряд", "Что делать", "Петель"),
            rows = rows,
        )
    }

    private fun sleeveTable(p: SetInPlan): RowTable {
        val s = p.sleeve
        val ev = sortedMapOf<Int, MutableList<Ev>>()
        fun add(e: Ev) { ev.getOrPut(e.row) { mutableListOf() }.add(e) }
        s.incRows.forEach { add(Ev(it, "Прибавка с обоих краёв (по 1 п.)", 2)) }
        add(Ev(s.capStart, "Закрыть ${s.shelf} п. в начале ряда", -s.shelf))
        add(Ev(s.capStart + 1, "Закрыть ${s.shelf} п. в начале ряда", -s.shelf))
        s.capSteps.forEach {
            when (it.kind) {
                CapKind.TWO_EVERY_2 -> {
                    add(Ev(it.row, "Закрыть 2 п. в начале ряда", -2))
                    add(Ev(it.row + 1, "Закрыть 2 п. в начале ряда", -2))
                }
                else -> add(Ev(it.row, "Убавка с обоих краёв (по 1 п.)", -2))
            }
        }
        var count = s.castOn
        val rows = mutableListOf(TableRow(listOf("1–${s.ribRows}", "Манжета, резинка 1×1", "$count"), row = 1))
        for ((row, list) in ev) {
            count += list.sumOf { it.delta }
            rows += TableRow(listOf("$row", list.joinToString("; ") { it.text }, "$count"), highlight = true, row = row)
        }
        val last = s.totalRows + 1
        rows += TableRow(listOf("$last", "Закрыть все ${s.topStitches} п. верха оката", "0"), highlight = true, row = last)
        return RowTable(
            title = "Рукав по рядам",
            note = "Нечётные ряды — с лицевой стороны. Ряды без пометки вяжутся по рисунку без изменений.",
            columns = listOf("Ряд", "Что делать", "Петель"),
            rows = rows,
        )
    }

    // ───────────────────────────── выкройки ─────────────────────────────

    private fun mirror(pts: List<Pt>, w: Double): List<Pt> = pts.reversed().map { Pt(w - it.x, it.y) }

    private fun schematicBody(p: SetInPlan, front: Boolean): Schematic {
        val b = p.body
        val g = p.input.gauge
        val sc = g.stitchesPerCm
        val rc = g.rowsPerCm
        fun cx(st: Int) = st / sc
        fun ry(r: Int) = r / rc
        val w = cx(b.castOn)
        val yRib = ry(b.ribRows)
        val yA = ry(b.armStart - 1)
        val yTop = ry(b.totalRows)
        val slopeCm = ry(2 * b.slopeRows.size)
        val neck = if (front) b.front else b.back
        // Правая сторона снизу вверх: от низа до плеча; левая — зеркально.
        val right = buildList {
            add(Pt(w, yRib)); add(Pt(w, yA)); add(Pt(w - cx(b.shelf), yA))
            add(Pt(w - cx(b.shelf), ry(b.armStart + 1)))
            for (i in 1..b.armDecreases) add(Pt(w - cx(b.shelf + i), ry(b.armStart + 1 + 2 * i)))
            add(Pt(w - cx(b.armholeTotal), yTop - slopeCm))
            add(Pt(w / 2 + cx(b.neckStitches) / 2, yTop))
            val yn = ry(neck.startRow - 1)
            add(Pt(w / 2 + cx(neck.centerBindOff) / 2, yn))
        }
        val left = mirror(right, w)
        val outline = right + left
        return Schematic(
            title = if (front) "Перед" else "Спинка",
            regions = listOf(Region(rect(0.0, 0.0, w, yRib), 1), Region(outline, 0)),
            dims = listOf(
                Dim("резинка ${fmtCm(yRib)} см", 0.0, yRib, Axis.HEIGHT),
                Dim("до проймы ${fmtCm(yA - yRib)} см", yRib, yA, Axis.HEIGHT),
                Dim("пройма ${fmtCm(yTop - yA)} см", yA, yTop, Axis.HEIGHT),
                Dim("${fmtCm(w)} см · ${b.castOn} п.", 0.0, w, Axis.WIDTH),
            ),
            caption = (if (front) "Горловина переда глубже: ${fmtCm(ry(neck.rows))} см, середина ${neck.centerBindOff} п."
            else "Горловина спинки неглубокая: ${fmtCm(ry(neck.rows))} см, середина ${neck.centerBindOff} п.") +
                " Плечи на выкройке — ${b.shoulderStitches} п. каждое.",
        )
    }

    private fun schematicSleeve(p: SetInPlan): Schematic {
        val s = p.sleeve
        val g = p.input.gauge
        val sc = g.stitchesPerCm
        val rc = g.rowsPerCm
        fun cx(st: Int) = st / sc
        fun ry(r: Int) = r / rc
        val bw = cx(s.bicepsStitches)
        val mid = bw / 2
        val yRib = ry(s.ribRows)
        val yCap = ry(s.capStart - 1)
        val yTop = ry(s.totalRows)
        var width = s.bicepsStitches - 2 * s.shelf
        val right = buildList {
            add(Pt(mid + cx(s.castOn) / 2, yRib))
            add(Pt(mid + bw / 2, yCap))
            add(Pt(mid + cx(width) / 2, yCap))
            add(Pt(mid + cx(width) / 2, ry(s.capStart + 1)))
            for (st in s.capSteps) {
                width -= 2 * st.kind.stitches
                add(Pt(mid + cx(width) / 2, ry(st.row)))
            }
            add(Pt(mid + cx(s.topStitches) / 2, yTop))
        }
        val left = mirror(right, bw)
        val cuff = rect(mid - cx(s.castOn) / 2, 0.0, mid + cx(s.castOn) / 2, yRib)
        return Schematic(
            title = "Рукав",
            regions = listOf(Region(cuff, 1), Region(right + left, 0)),
            dims = listOf(
                Dim("манжета ${fmtCm(yRib)} см", 0.0, yRib, Axis.HEIGHT),
                Dim("до оката ${fmtCm(yCap - yRib)} см", yRib, yCap, Axis.HEIGHT),
                Dim("окат ${fmtCm(yTop - yCap)} см", yCap, yTop, Axis.HEIGHT),
                Dim("${fmtCm(bw)} см · ${s.bicepsStitches} п. у плеча", 0.0, bw, Axis.WIDTH),
            ),
            caption = "Манжета ${s.castOn} п., у плеча ${s.bicepsStitches} п., верх оката ${s.topStitches} п.",
        )
    }

    /** Площадь многоугольника выкройки (формула шнурования) плюс резинка. */
    private fun area(s: Schematic): Double = s.regions.sumOf { r ->
        val pts = r.outline
        abs(pts.indices.sumOf { i -> val a = pts[i]; val c = pts[(i + 1) % pts.size]; a.x * c.y - c.x * a.y }) / 2
    }

    // ───────────────────────────── описание ─────────────────────────────

    private fun describe(p: SetInPlan): List<Step> {
        val i = p.input
        val b = p.body
        val s = p.sleeve
        val g = i.gauge
        val rc = g.rowsPerCm
        val sc = g.stitchesPerCm
        val widthCm = b.castOn / sc
        fun cmR(rows: Int) = fmtCm(rows / rc)
        val shoulderCmTxt = fmtCm(b.topStitches / sc)

        val slopeText = if (b.slopeRows.isEmpty()) {
            "Плечи прямые. В ряду ${b.finalBindOffRow} закройте все оставшиеся петли на каждом плече (по ${b.shoulderStitches} п.)."
        } else {
            val steps = b.slopeSteps
            val parts = b.slopeRows.mapIndexed { j, r ->
                "в ряду $r закройте ${steps[j]} п. в начале ряда у правого плеча, в ряду ${r + 1} — ${steps[j]} п. в начале ряда у левого плеча"
            }
            "Скос плеча (правое и левое — если смотреть на деталь с лицевой стороны): " + parts.joinToString("; ") +
                ". В ряду ${b.finalBindOffRow} закройте оставшиеся ${steps.last()} п. на каждом плече. " +
                "Так плечо получает скос высотой около ${cmR(2 * b.slopeRows.size)} см."
        }

        fun neckText(n: NeckPlan, name: String) =
            "Ряд ${n.startRow}: довяжите до середины, закройте ${n.centerBindOff} п. посередине (горловина $name), довяжите ряд. " +
                "Дальше плечи вяжутся отдельными клубками: в каждом ряду сначала провяжите одно плечо, затем вторым клубком другое. " +
                "Убавляйте у горловины по 1 п. с каждой стороны в лицевых рядах " +
                "${runs(n.decRows).removePrefix("ряды ").removePrefix("ряд ")} (${n.decreases} ${plural(n.decreases, "раз", "раза", "раз")} через ряд)."

        return buildList {
            add(
                Step(
                    "Что получится",
                    "Свитер на грудь ${fmtCm(i.chestCm)} см (посадка «${i.ease.title.lowercase()}»): спинка и перед шириной " +
                        "${fmtCm(widthCm)} см, длиной ${fmtCm(b.totalRows / rc)} см, пройма ${fmtCm(b.armRows / rc)} см, плечи " +
                        "${shoulderCmTxt} см. Рукав: от манжеты до подмышки ${cmR(s.capStart - 1)} см, окат сверху ещё ${cmR(s.capRows)} см, у плеча ${fmtCm(s.bicepsStitches / sc)} см. " +
                        "Плотность 10 см = ${fmtCm(g.stitchesPer10cm)} п. × ${fmtCm(g.rowsPer10cm)} р. Все ряды ниже считайте от первого ряда " +
                        "после набора; ряд 1 — лицевой.",
                    listOf("gauge", "flat"),
                )
            )
            add(
                Step(
                    "Спинка: набор и резинка",
                    "Наберите ${stitchesWord(b.castOn)} и вяжите резинкой 1×1 ${rowsWord(b.ribRows)} " +
                        "(${cmR(b.ribRows)} см). В лицевом ряду вяжите 1 лицевую, 1 изнаночную и так до конца: " +
                        "ряд начинается и заканчивается лицевой. В изнаночных рядах петли вяжите так, как они выглядят: лицевые лицевыми, " +
                        "изнаночные изнаночными. Потом вяжите лицевой гладью: лицевые ряды лицевыми петлями, изнаночные изнаночными. " +
                        "Дальше без изменений до ряда ${b.armStart - 1} (всего ${cmR(b.armStart - 1)} см).",
                    listOf("cast_on", "rib1", "flat", "setin_stockinette"),
                )
            )
            add(
                Step(
                    "Спинка: пройма",
                    "Ряд ${b.armStart}: закройте ${b.shelf} п. в начале ряда и довяжите его. Ряд ${b.armStart + 1}: " +
                        "закройте ${b.shelf} п. в начале ряда и довяжите. " + (if (b.armDecreases > 0)
                        "Дальше убавляйте по 1 п. с каждого края через ряд, в лицевых рядах " +
                            "${runs(b.armDecRows).removePrefix("ряды ").removePrefix("ряд ")} (всего ${b.armDecreases} ${plural(b.armDecreases, "раз", "раза", "раз")}): " +
                            "1 лицевая, две вместе с наклоном влево, довяжите до трёх последних петель, две вместе лицевой, 1 лицевая. "
                    else "") +
                        "После проймы на спицах ${b.topStitches} п. (${shoulderCmTxt} см — ширина плеч). Пройма всего ${rowsWord(b.armRows)}, " +
                        "${cmR(b.armRows)} см; ряды без убавок вяжите по рисунку.",
                    listOf("bind_off", "ssk", "k2tog", "setin_shelf"),
                )
            )
            add(
                Step(
                    "Спинка: горловина и плечи",
                    neckText(b.back, "спинки") + " На каждом плече останется по ${b.shoulderStitches} п. " + slopeText,
                    listOf("bind_off", "ssk", "k2tog"),
                )
            )
            add(
                Step(
                    "Перед",
                    "Вяжите так же, как спинку, — набор ${b.castOn} п., резинка, гладь и пройма — до ряда ${b.front.startRow - 1} включительно. " +
                        neckText(b.front, "переда") + " На каждом плече останется по ${b.shoulderStitches} п. " + slopeText,
                    listOf("bind_off", "ssk", "k2tog"),
                )
            )
            add(
                Step(
                    "Рукав: манжета и прибавки",
                    "Наберите ${stitchesWord(s.castOn)}. Резинка 1×1 — ${rowsWord(s.ribRows)} (${cmR(s.ribRows)} см). Дальше гладью, " +
                        "и с обоих краёв прибавляйте по 1 петле (прибавка из протяжки через одну петлю от края) " +
                        "${s.increases} ${plural(s.increases, "раз", "раза", "раз")} в лицевых рядах: ${s.incRows.joinToString(", ")}. " +
                        "К ряду ${s.capStart - 1} на спицах будет ${s.bicepsStitches} п. (${fmtCm(s.bicepsStitches / sc)} см у плеча). " +
                        "Прибавки разложены ровно по длине рукава.",
                    listOf("cast_on", "rib1", "flat", "m1"),
                )
            )
            add(
                Step(
                    "Рукав: окат",
                    capText(p),
                    listOf("bind_off", "ssk", "k2tog", "setin_shelf", "setin_cap"),
                )
            )
            add(
                Step(
                    "Сборка: плечевые и боковые швы",
                    "Приколите детали булавками. Сначала сшейте плечевые швы: приложите закрытые края спинки и переда и соедините " +
                        "их петля к петле (на плече ${b.shoulderStitches} п.). Затем вшейте рукава швом «матрац»: середину верха оката приколите к плечевому шву, " +
                        "полочки оката (по ${s.shelf} п.) — к полочкам проймы, остальное равномерно. Окат на ${fmtCm(s.capLineCm - p.armholeLoopCm)} см длиннее " +
                        "проймы — эта разница распределяется по шву. Потом швом «матрац» сшейте боковые швы корпуса (${cmR(b.armStart - 1)} см) " +
                        "и швы рукавов (${cmR(s.capStart - 1)} см) одной линией от манжеты до низа проймы.",
                    listOf("seam", "ends", "setin_cap"),
                )
            )
            val pick = pickUp(p)
            add(
                Step(
                    "Сборка: горловина",
                    "По краю горловины наберите около $pick петель: по 1 п. на каждую закрытую петлю (${b.front.centerBindOff + b.back.centerBindOff} п.), " +
                        "по 3 п. на каждые 4 ряда вдоль краёв (${pickSides(p)} п.) и по 1 п. на каждую убавку (${pickDecs(p)} п.), " +
                        "итог округлён до чётного, " +
                        "соедините в круг и вяжите резинкой 1×1 по кругу " +
                        "${rowsWord(evenNear(min(i.ribCm, 3.0) * rc))} (около ${fmtCm(min(i.ribCm, 3.0))} см). Закройте петли по рисунку, не туго.",
                    listOf("pick_up", "rib1", "bind_off", "ends"),
                )
            )
        }
    }

    private fun pickSides(p: SetInPlan): Int = (0.75 * (2 * p.body.front.rows + 2 * p.body.back.rows)).roundToInt()

    private fun pickDecs(p: SetInPlan): Int = 2 * p.body.front.decreases + 2 * p.body.back.decreases

    /** Сколько петель набрать по горловине (чётное число, чтобы резинка 1×1 по кругу сошлась). */
    fun pickUp(p: SetInPlan): Int {
        val b = p.body
        val raw = b.front.centerBindOff + b.back.centerBindOff + pickSides(p) + pickDecs(p)
        return if (raw % 2 == 0) raw else raw + 1
    }

    private fun capText(p: SetInPlan): String {
        val s = p.sleeve
        val rc = p.input.gauge.rowsPerCm
        val groups = mutableListOf<Pair<CapKind, MutableList<Int>>>()
        for (st in s.capSteps) {
            if (groups.isNotEmpty() && groups.last().first == st.kind) groups.last().second += st.row
            else groups += st.kind to mutableListOf(st.row)
        }
        val body = groups.joinToString(" ") { (kind, rows) ->
            val times = rows.size
            val head = runs(rows).replaceFirstChar { it.uppercase() }
            when (kind) {
                CapKind.ONE_EVERY_2 -> "$head: убавка по 1 п. с каждого края через ряд, в лицевых рядах ($times ${plural(times, "раз", "раза", "раз")})."
                CapKind.ONE_EVERY_4 -> "$head: убавка по 1 п. с каждого края в каждом 4-м ряду, то есть в каждом втором лицевом " +
                    "($times ${plural(times, "раз", "раза", "раз")}): ряды ${rows.joinToString(", ")}."
                CapKind.TWO_EVERY_2 -> "Ряды ${rows.first()}–${rows.last() + 1}: в начале каждого ряда закройте по 2 п. (${rowsWord(times * 2)} подряд)."
            }
        }
        return "Ряды ${s.capStart} и ${s.capStart + 1}: закройте по ${s.shelf} п. в начале ряда (полочки оката). $body " +
            "Убавка с каждого края: 1 лицевая, две вместе с наклоном влево, дальше до трёх последних петель, две вместе лицевой, 1 лицевая. " +
            "Ряд ${s.totalRows + 1}: закройте оставшиеся ${s.topStitches} п. Высота оката ${fmtCm(s.capRows / rc)} см. " +
            "Линия оката ${fmtCm(s.capLineCm)} см при длине проймы ${fmtCm(p.armholeLoopCm)} см: запас " +
            "${fmtCm(s.capLineCm - p.armholeLoopCm)} см распределите по шву."
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val SET_IN_TERMS: List<Term> = listOf(
    Term(
        "setin_stockinette", "Лицевая гладь туда и обратно",
        "Когда вяжут не по кругу, а поворотными рядами: лицевой ряд (с правой стороны) — все петли лицевые, " +
            "изнаночный ряд (с обратной стороны) — все петли изнаночные. С лицевой стороны получаются ровные «косички» из петель."
    ),
    Term(
        "setin_shelf", "Полочка проймы",
        "Первые петли проймы закрывают сразу, в начале двух рядов подряд. На краю получается ступенька-«полочка». " +
            "Такая же полочка есть у рукава, и при сшивании они ложатся друг на друга под мышкой."
    ),
    Term(
        "setin_cap", "Окат рукава",
        "Верхняя часть рукава, которая вшивается в пройму. Она сужается к верху убавками и закрывается небольшой верхушкой. " +
            "Длина линии оката должна быть чуть больше длины проймы, иначе рукав будет стягивать плечо."
    ),
)
