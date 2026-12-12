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
import io.github.bergru.petelka.engine.knit.BODY_SIZES
import io.github.bergru.petelka.engine.knit.BodyGroup
import io.github.bergru.petelka.engine.knit.Ease
import io.github.bergru.petelka.engine.knit.SweaterFields
import io.github.bergru.petelka.engine.knit.SweaterInputs
import io.github.bergru.petelka.engine.knit.bodyPresets
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rect
import io.github.bergru.petelka.engine.roundToMultiple
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Столбик, которым вяжется полотно. [lift] — на сколько воздушных петель цепочка набора длиннее числа
 * петель (первый столбик заменяют петли подъёма). [turning] — петли подъёма в начале ряда.
 * [scRatio] — высота ряда сбн относительно ряда этого столбика (приблизительно, для низа из сбн).
 */
enum class SweaterStitch(
    val title: String,
    val lift: Int,
    val turning: Int,
    val term: String,
    val scRatio: Double,
    val short: String,
    /** Номер цепочки от крючка, в которую идёт первый столбик первого ряда. */
    val startChain: Int,
) {
    DC("Столбик с накидом", 2, 3, "dc", 0.45, "ссн", 4),
    HDC("Полустолбик с накидом", 1, 2, "hdc", 0.65, "пссн", 3),
}

/** Низ изделия и манжеты. */
enum class SweaterHem(val title: String) {
    RELIEF("Рельефная резинка"),
    SC("Ряды сбн"),
}

data class CrochetSweaterInput(
    val gauge: Gauge,
    val stitch: SweaterStitch,
    val hem: SweaterHem,
    val ease: Ease,
    val chestCm: Double,
    val lengthCm: Double,
    val sleeveCm: Double,
    val wristCm: Double,
    val neckCm: Double,
    val hemCm: Double,
) {
    /** Запас к обхвату груди, см. */
    val easeCm: Double get() = ease.chestEaseCm(chestCm)
}

/** Прибавка рукава: в ряду [row] добавляют по [perEdge] петель с каждого края, в ряду становится [stitches] петель. */
data class SleeveIncrease(val row: Int, val perEdge: Int, val stitches: Int)

data class CrochetSweaterPlan(
    val input: CrochetSweaterInput,
    /** Ширина полотна перед/спинка в петлях (чётное). */
    val bodyStitches: Int,
    val bodyChain: Int,
    val hemRows: Int,
    /** Ряды выше низа у спинки. */
    val bodyRows: Int,
    val totalBodyRows: Int,
    /** Глубина выреза переда в рядах и в сантиметрах. */
    val neckDropRows: Int,
    val neckDropCm: Double,
    val neckStitches: Int,
    val shoulderStitches: Int,
    /** Последний ряд переда, который вяжется целиком. */
    val splitAfterRow: Int,
    /** Глубина спущенной проймы, см. */
    val armholeCm: Double,
    val armholeRows: Int,
    val cuffStitches: Int,
    val topStitches: Int,
    val sleeveChain: Int,
    val cuffHemCm: Double,
    val cuffHemRows: Int,
    /** Длина детали рукава, см: ровно внутренний шов (подмышка - запястье), спуск плеча уже учтён. */
    val sleevePieceCm: Double,
    val sleeveMainRows: Int,
    val totalSleeveRows: Int,
    val increases: List<SleeveIncrease>,
    val neckEdgeStitches: Int,
    val fabricAreaCm2: Double,
) {
    val gauge: Gauge get() = input.gauge
    val bodyWidthCm: Double get() = gauge.cmOfStitches(bodyStitches)
    val shoulderCm: Double get() = gauge.cmOfStitches(shoulderStitches)
    val neckWidthCm: Double get() = gauge.cmOfStitches(neckStitches)
    val cuffWidthCm: Double get() = gauge.cmOfStitches(cuffStitches)
    val topWidthCm: Double get() = gauge.cmOfStitches(topStitches)
}

object CrochetSweater : Pattern {
    override val id = "crochet_sweater"
    override val craft = Craft.CROCHET
    override val title = "Свитер крючком"
    override val hint = "Прямые детали со спущенным плечом"
    override val intro = "Самый простой крой для первого свитера: перед и спинка — два прямоугольника, " +
        "рукава — две трапеции, плечо спущено. Детали вяжутся плоско поворотными рядами и сшиваются. " +
        "Понадобятся крючок, пряжа и иголка с большим ушком для сборки."

    /** Запас рукава по запястью: рука с кистью должна пройти в манжету. */
    private const val WRIST_EASE_CM = 5.0

    /** Глубина проймы = эта доля готового обхвата груди (ширина рукава вверху = 2 × глубина). */
    private const val ARMHOLE_SHARE = 0.19
    private const val ARMHOLE_MIN_CM = 9.0
    private const val ARMHOLE_MAX_CM = 30.0

    /** Вырез переда: доля длины изделия, но не меньше и не больше. */
    private const val NECK_DROP_SHARE = 0.10
    private const val NECK_DROP_MIN_CM = 4.0
    private const val NECK_DROP_MAX_CM = 8.0

    /** Манжета не выше этого, даже если низ свитера выше. */
    private const val CUFF_HEM_MAX_CM = 8.0

    /** Больше трёх петель за раз с края не прибавляем. */
    private const val MAX_INC_PER_EDGE = 3

    private fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b

    /** Каждое плечо у выреза не уже этого. */
    private const val MIN_SHOULDER_CM = 5.0

    const val STITCH = "stitch"
    const val HEM_STYLE = "hem_style"
    const val FIT = SweaterFields.EASE
    const val CHEST = SweaterFields.CHEST
    const val LENGTH = SweaterFields.LENGTH
    const val SLEEVE = SweaterFields.SLEEVE
    const val WRIST = SweaterFields.WRIST
    const val NECK = SweaterFields.NECK_WIDTH
    const val HEM = "hem"

    /** Варианты свободы: облегающий для спущенного плеча не подходит. */
    private val EASES = listOf(Ease.STRAIGHT, Ease.LOOSE, Ease.OVERSIZE)

    override val inputs = Inputs.crochetGauge("тем столбиком, который выберете ниже,") + listOf(
        ChoiceInput(
            STITCH, "Узор", "Основной столбик",
            SweaterStitch.entries.map { Option(it.name, it.title) }, SweaterStitch.DC.name,
            hint = "Столбик с накидом вяжется быстрее и даёт мягкое полотно. Полустолбик плотнее и ниже.",
            terms = listOf("dc", "hdc"),
        ),
        ChoiceInput(
            HEM_STYLE, "Узор", "Низ и манжеты",
            SweaterHem.entries.map { Option(it.name, it.title) }, SweaterHem.RELIEF.name,
            hint = "Рельефная резинка тянется и держит форму. Ряды сбн проще: подойдёт, если рельеф пока пугает.",
            terms = listOf("cs_relief", "sc"),
        ),
        SweaterInputs.chest(),
        ChoiceInput(
            FIT, "Фасон", "Как сидит",
            EASES.map { Option(it.name, it.title) }, Ease.LOOSE.name,
            hint = "Запас к обхвату груди: прямой 10 %, свободный 18 %, оверсайз 28 %. " +
                "Крой со спущенным плечом облегающим не бывает.",
        ),
        NumberInput(
            LENGTH, "Размер", "Длина свитера", "см", 30.0..100.0,
            missing = "Введите длину свитера или выберите размер в списке.",
            outOfRange = "Длина свитера обычно от 30 до 100 см.",
            hint = "От плеча у шеи до нижнего края, вместе с низом.",
        ),
        NumberInput(
            SLEEVE, "Размер", "Длина рукава", "см", 15.0..80.0,
            missing = "Введите длину рукава или выберите размер в списке.",
            outOfRange = "Длина рукава обычно от 15 до 80 см.",
            hint = "Внутренний шов: от подмышки до запястья. Вяжите рукав ровно такой длины: спуск плеча уже учтён.",
            terms = listOf("cs_drop"),
        ),
        SweaterInputs.wrist(),
        SweaterInputs.neckWidth(),
        NumberInput(
            HEM, "Размер", "Высота низа", "см", 2.0..12.0,
            missing = "Введите высоту низа, например 6.",
            outOfRange = "Высота низа обычно от 2 до 12 см.",
            hint = "Такая же резинка идёт и на манжетах, но манжеты не выше 8 см.",
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "15", Inputs.ROWS to "8", STITCH to SweaterStitch.DC.name, HEM_STYLE to SweaterHem.RELIEF.name,
        CHEST to "96", FIT to Ease.STRAIGHT.name, LENGTH to "60", SLEEVE to "44", WRIST to "16", NECK to "22", HEM to "6",
    )

    /** Глубина выреза переда, см. */
    private fun neckDropFor(lengthCm: Double) = (lengthCm * NECK_DROP_SHARE).coerceIn(NECK_DROP_MIN_CM, NECK_DROP_MAX_CM)

    /**
     * Наименьший обхват проёма горловины, см: голова должна пройти. Взрослому не меньше 50 см, ребёнку меньше
     * (по таблице размеров обхват горловины 38 см у малыша ... 50 у подростка; здесь - линейно от груди).
     */
    private fun minOpeningCm(chestCm: Double) = (0.38 * chestCm + 18.0).coerceIn(38.0, 50.0)

    /** Наименьшая ширина горловины, см, чтобы обхват проёма (2 × ширина + 2 × глубина выреза) был достаточным. */
    private fun minNeckWidthCm(chestCm: Double, lengthCm: Double) = (minOpeningCm(chestCm) - 2 * neckDropFor(lengthCm)) / 2

    /**
     * Размеры - из общей таблицы [BODY_SIZES]: грудь, длина, рукав (внутренний шов), запястье. Ширина
     * горловины берётся из таблицы, но не меньше нужной, чтобы голова прошла. Низ: 4 см детям, 6 см взрослым.
     */
    override val presetsLabel = "Подставить размер"
    override val presets = BODY_SIZES.map { s ->
        val base = bodyPresets(setOf(CHEST, LENGTH, SLEEVE, WRIST)).first { it.title == s.title }
        val neck = maxOf(s.neckWidthCm, ceil(minNeckWidthCm(s.chestCm, s.lengthCm)))
        Preset(
            s.title,
            base.values + mapOf(NECK to fmtCm(neck), HEM to if (s.group == BodyGroup.KIDS) "4" else "6"),
        )
    }

    override fun compute(v: Values): Calc<PatternResult> {
        val input = CrochetSweaterInput(
            v.gauge(), SweaterStitch.valueOf(v.choice(STITCH)), SweaterHem.valueOf(v.choice(HEM_STYLE)),
            Ease.valueOf(v.choice(FIT)), v.num(CHEST), v.num(LENGTH), v.num(SLEEVE), v.num(WRIST),
            v.num(NECK), v.num(HEM),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    /** Число рядов низа: рельефная резинка — как основное полотно, ряды сбн ниже, поэтому их больше. */
    private fun hemRowsFor(i: CrochetSweaterInput, cm: Double): Int {
        val perCm = i.gauge.rowsPerCm
        val rows = if (i.hem == SweaterHem.RELIEF) cm * perCm else cm * perCm / i.stitch.scRatio
        return maxOf(2, rows.roundToInt())
    }

    /** Цепочка набора: петли плюс подъём. У низа из сбн подъём — одна петля, у резинки — как у столбика. */
    private fun chainFor(i: CrochetSweaterInput, stitches: Int): Int =
        stitches + if (i.hem == SweaterHem.SC) 1 else i.stitch.lift

    fun plan(i: CrochetSweaterInput): Calc<CrochetSweaterPlan> {
        val g = i.gauge
        val perCm = g.stitchesPerCm

        // Ширина детали: половина готового обхвата. Чётное число петель — чтобы резинка 1×1 сошлась.
        val bodyWidth = (i.chestCm + i.easeCm) / 2
        val bodyStitches = roundToMultiple(bodyWidth * perCm, 2)

        // Спущенная пройма: рукав сверху шириной 2 × глубину, в сумме проймы спереди и сзади.
        val armholeCm = (ARMHOLE_SHARE * (i.chestCm + i.easeCm)).coerceIn(ARMHOLE_MIN_CM, ARMHOLE_MAX_CM)
        val topStitches = roundToMultiple(2 * armholeCm * perCm, 2)

        // Вырез переда.
        val neckDropCm = neckDropFor(i.lengthCm)
        val opening = 2 * i.neckCm + 2 * neckDropCm
        if (opening < minOpeningCm(i.chestCm)) {
            return invalid(
                NECK,
                "Проём горловины выйдет ${fmtCm(opening)} см по краю (2 × ${fmtCm(i.neckCm)} + 2 × ${fmtCm(neckDropCm)} см вырез), " +
                    "а голове нужно не меньше ${fmtCm(minOpeningCm(i.chestCm))} см. " +
                    "Сделайте ширину горловины не меньше ${fmtCm(ceil(minNeckWidthCm(i.chestCm, i.lengthCm)))} см.",
            )
        }
        val neckStitches = roundToMultiple(i.neckCm * perCm, 2)
        val shoulderStitches = (bodyStitches - neckStitches) / 2
        if (shoulderStitches < 1 || g.cmOfStitches(shoulderStitches) < MIN_SHOULDER_CM) {
            return invalid(
                NECK,
                "Горловина ${fmtCm(i.neckCm)} см слишком широка для свитера шириной ${fmtCm(g.cmOfStitches(bodyStitches))} см: " +
                    "на каждое плечо остаётся меньше ${fmtCm(MIN_SHOULDER_CM)} см. Сделайте горловину уже или свитер свободнее.",
            )
        }

        // Ряды тела.
        val hemRows = hemRowsFor(i, i.hemCm)
        val bodyRows = g.rowsFor(i.lengthCm - i.hemCm)
        val neckDropRows = maxOf(2, g.rowsFor(neckDropCm))
        val armholeRows = g.rowsFor(armholeCm)
        if (i.lengthCm - armholeCm < i.hemCm + 8.0) {
            return invalid(
                LENGTH,
                "Свитер длиной ${fmtCm(i.lengthCm)} см слишком короткий для проймы глубиной ${fmtCm(armholeCm)} см: " +
                    "под проймой останется меньше ${fmtCm(i.hemCm + 8.0)} см. Увеличьте длину свитера, уменьшите высоту низа " +
                    "или выберите посадку «Прямой» — пройма станет мельче.",
            )
        }
        if (bodyRows < neckDropRows + 4) {
            return invalid(
                GENERAL_ERROR,
                "Пряжа слишком толстая или ряды слишком высокие: в свитере выйдет всего ${rowsWord(bodyRows)} выше низа, " +
                    "и вырез не поместится. Возьмите пряжу потоньше или проверьте плотность образца.",
            )
        }
        val totalBodyRows = hemRows + bodyRows

        // Рукав: верхний край 2 × глубина проймы встаёт в проём, поэтому длина детали = внутренний шов рукава.
        val sleevePiece = i.sleeveCm
        val cuffHemCm = minOf(i.hemCm, CUFF_HEM_MAX_CM)
        val cuffHemRows = hemRowsFor(i, cuffHemCm)
        val cuffStitches = roundToMultiple((i.wristCm + WRIST_EASE_CM) * perCm, 2)
        val incCount = (topStitches - cuffStitches) / 2
        if (incCount < 2) {
            return invalid(
                WRIST,
                "Запястье ${fmtCm(i.wristCm)} см почти такое же широкое, как верх рукава (${fmtCm(g.cmOfStitches(topStitches))} см): " +
                    "рукаву некуда расширяться. Проверьте мерку запястья или выберите посадку «Оверсайз»: верх рукава станет шире.",
            )
        }
        val sleeveMainRows = g.rowsFor(sleevePiece - cuffHemCm)
        // С каждого края надо добавить incCount петель. Если рядов мало, прибавляем сразу по 2-3 петли,
        // но не чаще чем через ряд. Последняя прибавка добирает остаток.
        val perEdge = (1..MAX_INC_PER_EDGE).firstOrNull { st -> sleeveMainRows >= 2 * ceilDiv(incCount, st) }
        if (sleevePiece < cuffHemCm + 8.0 || perEdge == null) {
            return invalid(
                SLEEVE,
                "Рукаву не хватает длины, чтобы плавно расшириться от запястья: нужно добавить по $incCount петель " +
                    "с каждого края, а длина детали всего ${fmtCm(sleevePiece)} см. " +
                    "Сделайте рукав длиннее или выберите посадку «Прямой»: тогда верх рукава уже.",
            )
        }
        val incRows = ceilDiv(incCount, perEdge)
        var width = cuffStitches
        val increases = (1..incRows).map { j ->
            val row = cuffHemRows + ((j - 0.5) * sleeveMainRows / incRows + 0.5).toInt()
            val add = minOf(perEdge, incCount - perEdge * (j - 1))
            width += 2 * add
            SleeveIncrease(row, add, width)
        }

        // Обвязка: по ровным краям (спинка и дно выреза) - как плотность по ширине, по вертикальным краям
        // выреза - 2-3 сбн на ряд (2,5 для ссн, 2 для пссн).
        val neckEdgeStitches = (2 * g.cmOfStitches(neckStitches) * perCm +
            2 * neckDropRows * (if (i.stitch == SweaterStitch.DC) 2.5 else 2.0)).roundToInt()

        // Площадь полотна, см²: спинка, перед без выреза, два рукава (трапеции + манжета).
        val bodyW = g.cmOfStitches(bodyStitches)
        val back = bodyW * i.lengthCm
        val front = back - g.cmOfStitches(neckStitches) * neckDropCm
        val sleeveArea = cuffHemCm * g.cmOfStitches(cuffStitches) +
            (sleevePiece - cuffHemCm) * (g.cmOfStitches(cuffStitches) + g.cmOfStitches(topStitches)) / 2
        val area = back + front + 2 * sleeveArea

        return Calc.Ok(
            CrochetSweaterPlan(
                input = i,
                bodyStitches = bodyStitches,
                bodyChain = chainFor(i, bodyStitches),
                hemRows = hemRows,
                bodyRows = bodyRows,
                totalBodyRows = totalBodyRows,
                neckDropRows = neckDropRows,
                neckDropCm = neckDropCm,
                neckStitches = neckStitches,
                shoulderStitches = shoulderStitches,
                splitAfterRow = totalBodyRows - neckDropRows,
                armholeCm = armholeCm,
                armholeRows = armholeRows,
                cuffStitches = cuffStitches,
                topStitches = topStitches,
                sleeveChain = chainFor(i, cuffStitches),
                cuffHemCm = cuffHemCm,
                cuffHemRows = cuffHemRows,
                sleevePieceCm = sleevePiece,
                                sleeveMainRows = sleeveMainRows,
                totalSleeveRows = cuffHemRows + sleeveMainRows,
                increases = increases,
                neckEdgeStitches = neckEdgeStitches,
                fabricAreaCm2 = area,
            )
        )
    }

    fun result(p: CrochetSweaterPlan): PatternResult {
        val i = p.input
        return PatternResult(
            headline = "Свяжите цепочку из ${p.bodyChain} ${chainWord2(p.bodyChain)} для спинки",
            summary = "Четыре детали: спинка и перед по ${stitchesWord(p.bodyStitches)} и ${rowsWord(p.totalBodyRows)}, " +
                "два рукава от ${stitchesWord(p.cuffStitches)} до ${stitchesWord(p.topStitches)}.",
            steps = describe(p),
            schematics = listOf(bodySchematic(p, front = false), bodySchematic(p, front = true), sleeveSchematic(p)),
            tables = listOf(sleeveTable(p)),
            fabricAreaCm2 = p.fabricAreaCm2,
            notes = buildList {
                add("Пряжу рассчитывайте с запасом на образец и сшивание.")
                if (i.hem == SweaterHem.SC) {
                    add("Число рядов сбн в низе приблизительное: ряд сбн ниже ряда выбранного столбика. Свяжите образец низа и поправьте.")
                }
                add("Длину рукава и свитера лучше проверить примеркой деталей до сшивания: связанное полотно часто тянется.")
            },
        )
    }

    private fun chainWord2(n: Int) = plural(n, "воздушной петли", "воздушных петель", "воздушных петель")

    private fun sleeveTable(p: CrochetSweaterPlan): RowTable = RowTable(
        title = "Прибавки рукава",
        note = "Для каждого рукава. В этих рядах добавляют петли с обоих краёв (как — в описании рукава). " +
            "Остальные ряды — ровно, без прибавок.",
        columns = listOf("Ряд", "Что сделать", "Петель в ряду"),
        rows = buildList {
            p.increases.forEach {
                add(TableRow(listOf("${it.row}", "+${it.perEdge} с каждого края", "${it.stitches}"), highlight = true, row = it.row))
            }
            if (p.totalSleeveRows > p.increases.last().row) {
                add(TableRow(listOf("${p.totalSleeveRows}", "последний ряд, закрепить нить", "${p.topStitches}"), row = p.totalSleeveRows))
            }
        },
    )

    /** Выкройка спинки или переда: низ — отдельным тоном, вырез переда — по расчёту. */
    private fun bodySchematic(p: CrochetSweaterPlan, front: Boolean): Schematic {
        val i = p.input
        val w = p.bodyWidthCm
        val h = i.hemCm
        val l = i.lengthCm
        val main: List<Pt> = if (!front) {
            rect(0.0, h, w, l)
        } else {
            val s = p.shoulderCm
            val d = l - p.neckDropCm
            listOf(Pt(0.0, h), Pt(w, h), Pt(w, l), Pt(w - s, l), Pt(w - s, d), Pt(s, d), Pt(s, l), Pt(0.0, l))
        }
        val dims = buildList {
            add(Dim("низ ${fmtCm(h)} см · ${p.hemRows} р.", 0.0, h, Axis.HEIGHT))
            if (front) {
                val d = l - p.neckDropCm
                add(Dim("до выреза ${fmtCm(d - h)} см", h, d, Axis.HEIGHT))
                add(Dim("вырез ${fmtCm(p.neckDropCm)} см · ${p.neckDropRows} р.", d, l, Axis.HEIGHT))
                add(Dim("горловина ${fmtCm(p.neckWidthCm)} см", p.shoulderCm, w - p.shoulderCm, Axis.WIDTH))
            } else {
                add(Dim("до плеча ${fmtCm(l - h)} см · ${p.bodyRows} р.", h, l, Axis.HEIGHT))
                add(Dim("горловина ${fmtCm(p.neckWidthCm)} см (не сшивается)", p.shoulderCm, w - p.shoulderCm, Axis.WIDTH))
            }
            add(Dim("${fmtCm(w)} см · ${p.bodyStitches} п.", 0.0, w, Axis.WIDTH))
        }
        // У спинки горловина - не вырез, а участок верхнего края между плечевыми швами: отмечаем светлой полоской.
        val neckMark = if (front) null else Region(rect(p.shoulderCm, l - 0.5, w - p.shoulderCm, l), tone = 2)
        return Schematic(
            title = if (front) "Перед" else "Спинка",
            regions = listOfNotNull(Region(rect(0.0, 0.0, w, h), tone = 1), Region(main, tone = 0), neckMark),
            dims = dims,
            caption = if (front) {
                "Вырез — прямоугольный; обвязка потом скруглит углы. Сверху боковых краёв ${fmtCm(p.armholeCm)} см " +
                    "оставляют не сшитыми — это пройма."
            } else {
                "Прямой прямоугольник, горловина отмечена светлой полоской между плечевыми швами. Сверху боковых краёв ${fmtCm(p.armholeCm)} см оставляют не сшитыми — это пройма."
            },
        )
    }

    private fun sleeveSchematic(p: CrochetSweaterPlan): Schematic {
        val top = p.topWidthCm
        val cuff = p.cuffWidthCm
        val off = (top - cuff) / 2
        val h = p.cuffHemCm
        val len = p.sleevePieceCm
        return Schematic(
            title = "Рукав (2 детали)",
            regions = listOf(
                Region(rect(off, 0.0, off + cuff, h), tone = 1),
                Region(listOf(Pt(off, h), Pt(off + cuff, h), Pt(top, len), Pt(0.0, len)), tone = 0),
            ),
            dims = listOf(
                Dim("манжета ${fmtCm(h)} см · ${p.cuffHemRows} р.", 0.0, h, Axis.HEIGHT),
                Dim("рукав ${fmtCm(len - h)} см · ${p.sleeveMainRows} р.", h, len, Axis.HEIGHT),
                Dim("верх ${fmtCm(top)} см · ${p.topStitches} п.", 0.0, top, Axis.WIDTH),
                Dim("низ ${fmtCm(cuff)} см · ${p.cuffStitches} п.", off, off + cuff, Axis.WIDTH),
            ),
            caption = "Верх рукава — ровно две глубины проймы (${fmtCm(p.armholeCm)} × 2 см). " +
                "Длина детали — внутренний шов рукава.",
        )
    }

    private fun stitchesGen(n: Int) = plural(n, "петли", "петель", "петель")
    private fun rowsGen(n: Int) = plural(n, "ряда", "рядов", "рядов")

    /** Начало работы: первый ряд по цепочке. */
    private fun firstRowText(p: CrochetSweaterPlan): String {
        val st = p.input.stitch
        return if (p.input.hem == SweaterHem.SC) {
            "Ряд 1: первый сбн — во 2-ю воздушную петлю от крючка, дальше по сбн в каждую воздушную петлю."
        } else {
            "Ряд 1: первый ${st.short} — в ${st.startChain}-ю воздушную петлю от крючка (${st.turning} пропущенные " +
                "петли считаются первым столбиком), дальше по ${st.short} в каждую воздушную петлю."
        }
    }

    /** Правило начала и конца ряда со 2-го ряда. */
    private fun nextRowsText(p: CrochetSweaterPlan, sc: Boolean): String {
        val st = p.input.stitch
        return if (sc) {
            "В начале каждого ряда — 1 воздушная петля подъёма (она не считается петлёй), первый сбн — в первую " +
                "петлю, последний — в последнюю."
        } else {
            "В начале ряда — ${st.turning} воздушные петли подъёма: они заменяют первый столбик, поэтому первую петлю " +
                "прошлого ряда пропустите. Последний столбик ряда вяжите в верхнюю воздушную петлю подъёма прошлого ряда."
        }
    }

    private fun hemText(p: CrochetSweaterPlan, rows: Int): String {
        return if (p.input.hem == SweaterHem.RELIEF) {
            val relief = if (rows >= 2) {
                "Ряд 2: чередуйте выпуклый рельефный столбик (крючок обходит ножку столбика спереди) и вогнутый " +
                    "(сзади). " + if (rows >= 3) {
                    "Дальше вяжите выпуклый над выпуклым, вогнутый над вогнутым — рубчики пойдут ровно вверх. "
                } else ""
            } else ""
            "Рельефная резинка, ${rowsWord(rows)}. ${firstRowText(p)} $relief${nextRowsText(p, false)} " +
                "Для резинки возьмите крючок на номер тоньше."
        } else {
            "Ряды сбн, ${rowsWord(rows)}. ${firstRowText(p)} ${nextRowsText(p, true)} Для низа возьмите крючок на номер тоньше."
        }
    }

    private fun describe(p: CrochetSweaterPlan): List<Step> {
        val i = p.input
        val st = i.stitch
        val hemTerms = if (i.hem == SweaterHem.RELIEF) listOf("cs_relief", st.term) else listOf("sc")
        val bodyW = fmtCm(p.bodyWidthCm)
        val firstHemLift =
            if (i.hem == SweaterHem.SC) "1 петля подъёма для сбн" else "${st.turning} петли подъёма считаются первым столбиком"
        val sleeveInc = p.increases.size
        val perEdge = p.increases.first().perEdge
        val gaps = p.increases.map { it.row }.zipWithNext { a, b -> b - a }
        val incRhythm = when {
            gaps.isEmpty() -> "один раз"
            gaps.min() == gaps.max() -> "каждый ${gaps.min()}-й ряд"
            else -> "через ${gaps.min()}–${gaps.max()} ${rowsGen(gaps.max())}"
        }
        val incHow = if (perEdge == 1) {
            "Слева: после подъёма не пропускайте первую петлю, а вяжите в неё столбик (слева станет на 1 петлю больше). " +
                "Справа: в последнюю петлю ряда вяжите 2 столбика (справа ещё на 1 петлю больше). Ряд станет на 2 петли длиннее."
        } else {
            "Слева: после подъёма не пропускайте первую петлю, а вяжите в неё столбик, и ещё по 2 столбика в каждую " +
                "из следующих ${perEdge - 1} петель. Справа: по 2 столбика в каждую из последних $perEdge петель. " +
                "Ряд станет на ${2 * perEdge} петель длиннее. В последнем из рядов с прибавками их может быть меньше — " +
                "это указано в таблице."
        }
        val topRow = p.totalBodyRows
        val sewRatio = fmtCm(p.topStitches.toDouble() / (2 * p.armholeRows))

        return buildList {
            add(
                Step(
                    "Что получится",
                    "Свитер на обхват груди ${fmtCm(i.chestCm)} см, ${i.ease.hint}: готовая ширина " +
                        "${fmtCm(i.chestCm + i.easeCm)} см, длина ${fmtCm(i.lengthCm)} см, рукав по внутреннему шву " +
                        "${fmtCm(i.sleeveCm)} см. Вяжется плоско, поворотными рядами, пока полотно не станет нужной длины. " +
                        "Спинка и перед — прямоугольники по $bodyW см; пройма глубиной ${fmtCm(p.armholeCm)} см " +
                        "(это ${rowsWord(p.armholeRows)}); верх рукава — ${fmtCm(2 * p.armholeCm)} см. Номер ряда считайте так: " +
                        "цепочка набора — ряд 0, первый ряд по цепочке — ряд 1. В этом описании подъём из " +
                        "${st.turning} воздушных петель считается первым столбиком ряда (${st.short}).",
                    listOf("gauge", "cs_drop", "flat", "turning_ch"),
                )
            )
            add(
                Step(
                    "Почему такой вырез",
                    "Вырез сделан самым простым способом, без убавок и круглых линий: у спинки горловина — прямая " +
                        "«лодочка» между плечевыми швами, а у переда посередине вверху остаётся прямоугольный вырез " +
                        "${fmtCm(p.neckWidthCm)} × ${fmtCm(p.neckDropCm)} см. Его вяжут, разделив полотно на две половины: " +
                        "каждое плечо — обычными прямыми рядами. Края потом скрывает обвязка и вырез становится мягким.",
                    listOf("cs_edge"),
                )
            )
            add(
                Step(
                    "Спинка: набор и низ",
                    "Свяжите цепочку из ${p.bodyChain} ${chainWord2(p.bodyChain)} (${p.bodyStitches} петель ширины плюс подъём: " +
                        "$firstHemLift). Ряды 1–${p.hemRows}: низ. ${hemText(p, p.hemRows)} В каждом ряду должно быть " +
                        "${stitchesWord(p.bodyStitches)}.",
                    listOf("ch", "turning_ch") + hemTerms,
                )
            )
            add(
                Step(
                    "Спинка: полотно",
                    "Ряды ${p.hemRows + 1}–$topRow (${rowsWord(p.bodyRows)}): ${st.title.lowercase()} " +
                        "по ${stitchesWord(p.bodyStitches)} в каждом ряду. ${nextRowsText(p, false)} " +
                        "Ровно, без прибавок и убавок. После ряда $topRow закрепите и обрежьте нить.",
                    listOf(st.term, "turning_ch"),
                )
            )
            add(
                Step(
                    "Перед: до выреза",
                    "Свяжите так же, как спинку: цепочка ${p.bodyChain} в. п., ряды 1–${p.hemRows} — низ, потом " +
                        "${st.title.lowercase()} по ${p.bodyStitches} петель до ряда ${p.splitAfterRow} включительно " +
                        "(${rowsWord(p.splitAfterRow - p.hemRows)} выше низа).",
                    listOf(st.term) + hemTerms,
                )
            )
            add(
                Step(
                    "Перед: вырез и плечи",
                    "Ряд ${p.splitAfterRow + 1}: первое плечо вяжите с того края, где сейчас рабочая нить. Свяжите " +
                        "${stitchesWord(p.shoulderStitches)} (${fmtCm(p.shoulderCm)} см) вместе с подъёмом и поверните работу — " +
                        "остальные петли не трогайте. Первое плечо ведите прямыми рядами до ряда $topRow " +
                        "(${rowsWord(p.neckDropRows)}), закрепите и обрежьте нить. Второе плечо: с лицевой стороны " +
                        "отсчитайте от первого плеча ${stitchesWord(p.neckStitches)} (${fmtCm(p.neckWidthCm)} см) — они " +
                        "остаются нетронутыми, — присоедините нить соединительным столбиком в следующую петлю и вяжите " +
                        "оставшиеся ${stitchesWord(p.shoulderStitches)} теми же рядами, до ряда $topRow включительно.",
                    listOf("slst", "flat"),
                )
            )
            add(
                Step(
                    "Рукав: набор и манжета",
                    "Цепочка ${p.sleeveChain} ${chainWord2(p.sleeveChain)} (${p.cuffStitches} петель — ${fmtCm(p.cuffWidthCm)} см, " +
                        "запястье ${fmtCm(i.wristCm)} см и 5 см запаса). Ряды 1–${p.cuffHemRows}: манжета высотой " +
                        "${fmtCm(p.cuffHemCm)} см. ${hemText(p, p.cuffHemRows)}",
                    listOf("ch", "turning_ch") + hemTerms,
                )
            )
            add(
                Step(
                    "Рукав: прибавки",
                    "С ряда ${p.cuffHemRows + 1} вяжите ${st.title.lowercase()}; подъём и конец ряда — как выше. " +
                        "Прибавок всего $sleeveInc, $incRhythm. $incHow Номера рядов с прибавками — в таблице. " +
                        "В итоге от ${p.cuffStitches} до ${p.topStitches} ${stitchesGen(p.topStitches)}, и рукав вверху шириной " +
                        "${fmtCm(p.topWidthCm)} см. Всего ${rowsWord(p.totalSleeveRows)}, длина детали ${fmtCm(p.sleevePieceCm)} см.",
                    listOf("inc", st.term),
                )
            )
            add(
                Step(
                    "Сборка",
                    "Разложите детали и приколите булавками. 1) Сшейте плечи: ${fmtCm(p.shoulderCm)} см у каждого " +
                        "плеча спинки и переда. 2) Верх рукава посредине приложите к плечевому шву, края — к боковым " +
                        "краям спинки и переда: на каждую сторону ровно по ${fmtCm(p.armholeCm)} см. Верх рукава — край " +
                        "из петель, край проймы — торцы рядов, поэтому на каждый ряд тела приходится около $sewRatio " +
                        "петли рукава. 3) Сшейте боковые швы и швы рукавов одной строчкой от манжеты до подмышки и дальше " +
                        "вниз до низа, по ряду на ряд. Шов делайте иглой с большим ушком, нитью той же пряжи.",
                    listOf("cs_whip", "cs_drop"),
                )
            )
            add(
                Step(
                    "Обвязка горловины",
                    "Крючком присоедините нить у плечевого шва и пройдите по краю горловины кругом: около " +
                        "${p.neckEdgeStitches} сбн — по спинке и по дну выреза по сбн на каждую петлю, по вертикальным " +
                        "краям выреза 2–3 сбн на каждый ряд, в углах выреза — по две " +
                        "петли. Закройте круг соединительным столбиком и свяжите ещё 1 круг сбн. Если горловина тянется, " +
                        "добавьте третий круг и слегка стяните.",
                    listOf("cs_edge", "sc", "slst"),
                )
            )
            add(
                Step(
                    "Завершение",
                    "Спрячьте все кончики ниток, смочите свитер и расправьте по выкройке: полотно из столбиков " +
                        "лучше сядет и выровняется.",
                    listOf("ends", "blocking"),
                )
            )
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val CROCHET_SWEATER_TERMS: List<Term> = listOf(
    Term(
        "cs_drop", "Спущенное плечо",
        "Крой, при котором плечевой шов лежит не на косточке плеча, а ниже, на верхней части руки. " +
            "Рукав пришивают прямым верхним краем к прямому краю спинки и переда: без выточек и округлых пройм. " +
            "Рукав вяжите по внутреннему шву, от подмышки до запястья: спуск плеча уже учтён, ничего вычитать не нужно."
    ),
    Term(
        "cs_relief", "Рельефная резинка",
        "Резинка из столбиков, которые вяжут не под верхние стенки петель, а вокруг «ножки» столбика предыдущего " +
            "ряда. Если по очереди вести крючок спереди и сзади ножки, полотно собирается в продольные " +
            "рубчики: выпуклый столбик (крючок спереди ножки) и вогнутый (сзади). Резинка тянется и держит край."
    ),
    Term(
        "cs_whip", "Шов «через край»",
        "Две детали кладут краями рядом, лицевой стороной вверх. Иглой с ниткой пряжи прокалывают по " +
            "одной петле с каждого края и затягивают так, чтобы нить сошлась в ровный невидный шов. " +
            "Столбики сшивают по одной на каждый столбик, чтобы шов не морщил."
    ),
    Term(
        "cs_edge", "Обвязка горловины",
        "Несколько кругов сбн вдоль края выреза. Они прячут неровные края, не дают горловине растягиваться " +
            "и скругляют углы прямоугольного выреза."
    ),
)
