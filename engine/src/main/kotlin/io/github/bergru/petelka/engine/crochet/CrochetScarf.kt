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
import io.github.bergru.petelka.engine.Region
import io.github.bergru.petelka.engine.ShowIf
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
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

enum class ScarfItem(val title: String) {
    SCARF("Шарф"),
    SNOOD("Снуд"),
    BLANKET("Плед"),
}

/** Как замкнуть снуд: связать полосу и сшить концы или сразу вязать трубой по кругу. */
enum class SnoodJoin(val title: String) {
    SEW("Связать полосу и сшить"),
    RING("Сразу кольцом, по кругу"),
}

/** Обвязка края: сколько кругов сбн вокруг готового полотна. */
enum class ScarfBorder(val title: String, val rounds: Int) {
    NONE("Без обвязки", 0),
    ONE("1 круг сбн", 1),
    TWO("2 круга сбн", 2),
}

data class CrochetScarfInput(
    val gauge: Gauge,
    val item: ScarfItem,
    val stitch: CrochetStitch,
    val widthCm: Double,
    val lengthCm: Double,
    val join: SnoodJoin = SnoodJoin.SEW,
    val border: ScarfBorder = ScarfBorder.NONE,
)

data class CrochetScarfPlan(
    val input: CrochetScarfInput,
    /** Столбиков в ряду (у снуда-кольца — в круге). */
    val stitchesAcross: Int,
    /** Рядов (у снуда-кольца — кругов). */
    val rows: Int,
    /** Цепочка основы, в. п. */
    val foundationChain: Int,
    val ring: Boolean,
    val actualWidthCm: Double,
    val actualLengthCm: Double,
    /** Примерное число сбн в одном круге обвязки. */
    val borderStitches: Int,
    /** Контрольные точки: (длина см, номер ряда) через каждые 10 см и последний ряд. */
    val checkpoints: List<Pair<Int, Int>>,
)

private fun rowsWordS(n: Int, ring: Boolean) =
    if (ring) "$n ${plural(n, "круг", "круга", "кругов")}" else "$n ${plural(n, "ряд", "ряда", "рядов")}"

object CrochetScarf : Pattern {
    override val id = "crochet_scarf_blanket"
    override val craft = Craft.CROCHET
    override val title = "Шарф, снуд, плед крючком"
    override val hint = "Полотно столбиками по размеру"
    override val intro = "Шарф, снуд и плед — это прямоугольное полотно одним столбиком: набираете цепочку " +
        "нужной ширины и вяжете ряды до нужной длины. Снуд ещё замыкают в кольцо, а края можно обвязать."

    const val ITEM = "item"
    const val STITCH = "stitch"
    const val WIDTH = "width"
    const val LENGTH = "length"
    const val SNOOD_H = "snood_h"
    const val SNOOD_C = "snood_c"
    const val JOIN = "join"
    const val BORDER = "border"

    private val FLAT = ShowIf(ITEM, ScarfItem.SCARF.name, ScarfItem.BLANKET.name)
    private val SNOOD_ONLY = ShowIf(ITEM, ScarfItem.SNOOD.name)

    private const val MAX_SCARF_WIDTH_HARD = 80.0
    private const val MIN_SCARF_LENGTH_HARD = 40.0
    private const val MAX_SCARF_WIDTH_SOFT = 40.0
    private const val MIN_SCARF_LENGTH_SOFT = 60.0
    private const val MAX_SNOOD_HEIGHT_SOFT = 60.0
    private const val MIN_SNOOD_LOOP_SOFT = 56.0
    private const val MIN_BLANKET_SIDE_SOFT = 40.0

    override val inputs = Inputs.crochetGauge("выбранным столбиком") + listOf(
        ChoiceInput(
            ITEM, "Изделие", "Что вяжем", ScarfItem.entries.map { Option(it.name, it.title) }, ScarfItem.SCARF.name,
        ),
        ChoiceInput(
            STITCH, "Изделие", "Каким столбиком", CrochetStitch.entries.map { Option(it.name, it.title) }, CrochetStitch.HDC.name,
            hint = "Сбн — плотное полотно, ссн — самое быстрое и мягкое. Образец для плотности вяжите тем же столбиком.",
            terms = listOf("sc", "hdc", "dc"),
        ),
        NumberInput(
            WIDTH, "Размер", "Ширина", "см", 3.0..250.0,
            missing = "Введите ширину полотна или выберите размер в списке.",
            outOfRange = "Ширина бывает от 3 до 250 см.",
            showIf = FLAT,
        ),
        NumberInput(
            LENGTH, "Размер", "Длина", "см", 20.0..300.0,
            missing = "Введите длину полотна или выберите размер в списке.",
            outOfRange = "Длина бывает от 20 до 300 см.",
            showIf = FLAT,
        ),
        NumberInput(
            SNOOD_H, "Размер", "Высота снуда", "см", 5.0..80.0,
            missing = "Введите высоту снуда: на сколько он закроет шею. Обычно 20–30 см.",
            outOfRange = "Высота снуда бывает от 5 до 80 см, обычно 20–30.",
            showIf = SNOOD_ONLY,
        ),
        NumberInput(
            SNOOD_C, "Размер", "Обхват по кругу", "см", 30.0..250.0,
            missing = "Введите обхват снуда по кругу, то есть длину всей петли. Хомут — около 60 см, в два оборота — около 120.",
            outOfRange = "Обхват снуда бывает от 30 до 250 см.",
            showIf = SNOOD_ONLY,
        ),
        ChoiceInput(
            JOIN, "Изделие", "Как замкнуть снуд", SnoodJoin.entries.map { Option(it.name, it.title) }, SnoodJoin.SEW.name,
            hint = "Кольцом проще: шва нет, но работа идёт по кругу.",
            terms = listOf("cscarf_join_ring", "seam"),
            showIf = SNOOD_ONLY,
        ),
        ChoiceInput(
            BORDER, "Изделие", "Обвязка края", ScarfBorder.entries.map { Option(it.name, it.title) }, ScarfBorder.NONE.name,
            hint = "Круги сбн вокруг края выравнивают его и не дают закручиваться.",
            terms = listOf("cscarf_border"),
        ),
    )

    // Скрытые поля тоже в примере: общий тест требует все числовые поля.
    override val example = mapOf(
        Inputs.STITCHES to "14", Inputs.ROWS to "11", ITEM to ScarfItem.SCARF.name, STITCH to CrochetStitch.HDC.name,
        WIDTH to "20", LENGTH to "150", SNOOD_H to "25", SNOOD_C to "60",
        JOIN to SnoodJoin.SEW.name, BORDER to ScarfBorder.ONE.name,
    )

    override val presetsLabel = "Подставить размер"

    // Размеры — ориентиры по привычным размерам готовых изделий (шарфы, хомуты, пледы), округлены.
    // Не взяты из одной таблицы: подгоняйте под себя. Детский плед 75×100 близок к размеру матраса
    // детской кроватки (60×120 см).
    override val presets = listOf(
        preset("Шарф взрослый 20×160", ScarfItem.SCARF, 20, 160),
        preset("Шарф узкий 12×140", ScarfItem.SCARF, 12, 140),
        preset("Шарф детский 15×110", ScarfItem.SCARF, 15, 110),
        snood("Снуд-хомут: высота 25, обхват 60", 25, 60),
        snood("Снуд в два оборота: высота 28, обхват 120", 28, 120),
        snood("Снуд детский: высота 20, обхват 50", 20, 50),
        preset("Плед для коляски 75×90", ScarfItem.BLANKET, 75, 90),
        preset("Плед детский 90×110", ScarfItem.BLANKET, 90, 110),
        preset("Плед на диван 120×150", ScarfItem.BLANKET, 120, 150),
        preset("Плед односпальный 150×200", ScarfItem.BLANKET, 150, 200),
        preset("Плед двуспальный 180×220", ScarfItem.BLANKET, 180, 220),
    )

    private fun preset(title: String, item: ScarfItem, w: Int, l: Int) =
        Preset(title, mapOf(ITEM to item.name, WIDTH to "$w", LENGTH to "$l"))

    private fun snood(title: String, h: Int, c: Int) =
        Preset(title, mapOf(ITEM to ScarfItem.SNOOD.name, SNOOD_H to "$h", SNOOD_C to "$c"))

    override fun compute(v: Values): Calc<PatternResult> {
        val item = ScarfItem.valueOf(v.choice(ITEM))
        val snood = item == ScarfItem.SNOOD
        val input = CrochetScarfInput(
            v.gauge(), item, CrochetStitch.valueOf(v.choice(STITCH)),
            if (snood) v.num(SNOOD_H) else v.num(WIDTH),
            if (snood) v.num(SNOOD_C) else v.num(LENGTH),
            if (snood) SnoodJoin.valueOf(v.choice(JOIN)) else SnoodJoin.SEW,
            ScarfBorder.valueOf(v.choice(BORDER)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    /**
     * Расчёт. Столбиков в ширину W = round(ширина × петель/см). Цепочка основы = W + [CrochetStitch.foundationExtra]:
     * сбн — W+1 (первый столбик во 2-ю в. п.), пссн — W+1 (в 3-ю; две пропущенные в. п. считаются первым
     * столбиком), ссн — W+2 (в 4-ю; три пропущенные в. п. считаются первым столбиком). Рядов R = round(длина × рядов/см).
     * Снуд кольцом: цепочка = N = round(обхват × петель/см), кругов = round(высота × рядов/см).
     */
    fun plan(input: CrochetScarfInput): Calc<CrochetScarfPlan> {
        val g = input.gauge
        val st = input.stitch
        val w = input.widthCm
        val l = input.lengthCm
        val snood = input.item == ScarfItem.SNOOD
        val ring = snood && input.join == SnoodJoin.RING
        // Поля формы, в которые попадают ширина полосы и её длина (у снуда — высота и обхват).
        val widthField = if (snood) SNOOD_H else WIDTH
        val lengthField = if (snood) SNOOD_C else LENGTH
        // Только явно нереальное — ошибка; остальное — заметка в результате.
        if (input.item == ScarfItem.SCARF) {
            if (w > MAX_SCARF_WIDTH_HARD) {
                return invalid(WIDTH, "Шарф шире ${fmtCm(MAX_SCARF_WIDTH_HARD)} см — это уже плед. Выберите «Плед» или сделайте шарф уже.")
            }
            if (l < MIN_SCARF_LENGTH_HARD) {
                return invalid(LENGTH, "Шарф короче ${fmtCm(MIN_SCARF_LENGTH_HARD)} см не обернуть вокруг шеи. Увеличьте длину или выберите «Снуд».")
            }
        }

        // Полоса: поперёк — [w] (у кольца — по обхвату [l]), вдоль — рядов.
        val across = ((if (ring) l else w) * g.stitchesPerCm).roundToInt()
        val rows = ((if (ring) w else l) * g.rowsPerCm).roundToInt()
        if (across < 4) {
            return invalid(
                if (ring) lengthField else widthField,
                "Получается меньше 4 столбиков в ряду. Возьмите пряжу потоньше или сделайте шире.",
            )
        }
        if (rows < 2) {
            return invalid(
                if (ring) widthField else lengthField,
                "Получается меньше 2 рядов. Возьмите пряжу потоньше или сделайте длиннее.",
            )
        }
        val chain = if (ring) across else across + st.foundationExtra
        val actualAcross = g.cmOfStitches(across)
        val actualRows = g.cmOfRows(rows)
        val (actualW, actualL) = if (ring) actualRows to actualAcross else actualAcross to actualRows


        val longSide = (rows * st.endsPerRow).roundToInt()
        val borderPerRound = when {
            input.border == ScarfBorder.NONE -> 0
            ring -> 2 * across
            input.item == ScarfItem.SNOOD -> 2 * longSide
            else -> 2 * longSide + 2 * across + 8
        }
        // Контрольные точки: длина вдоль вязания — через каждые 10 см (у кольца — высота).
        val along = actualRows
        val points = buildList<Pair<Int, Int>> {
            var cm = 10
            while (cm < along - 0.5) {
                val r = (cm * g.rowsPerCm).roundToInt().coerceIn(1, rows - 1)
                if (isEmpty() || r > last().second) add(cm to r)
                cm += 10
            }
            if (isEmpty() || last().second < rows) add(along.roundToInt() to rows)
        }
        return Calc.Ok(
            CrochetScarfPlan(input, across, rows, chain, ring, actualW, actualL, borderPerRound, points)
        )
    }

    fun result(p: CrochetScarfPlan): PatternResult {
        val i = p.input
        val g = i.gauge
        val borderCm = i.border.rounds * (1.0 / g.rowsPerCm) / i.stitch.heightVsSc
        val area = p.actualWidthCm * p.actualLengthCm +
            if (borderCm > 0) 2 * (p.actualWidthCm + p.actualLengthCm) * borderCm else 0.0
        val notes = buildList {
            when (i.item) {
                ScarfItem.SCARF -> {
                    if (i.widthCm > MAX_SCARF_WIDTH_SOFT) add("Шарф шире ${fmtCm(MAX_SCARF_WIDTH_SOFT)} см — это скорее палантин; он будет тяжёлым и широким.")
                    if (i.lengthCm < MIN_SCARF_LENGTH_SOFT) add("Шарф короче ${fmtCm(MIN_SCARF_LENGTH_SOFT)} см лишь слегка обнимет шею — это скорее манишка.")
                }
                ScarfItem.SNOOD -> {
                    if (i.widthCm > MAX_SNOOD_HEIGHT_SOFT) add("Снуд выше ${fmtCm(MAX_SNOOD_HEIGHT_SOFT)} см получится как накидка.")
                    if (i.lengthCm < MIN_SNOOD_LOOP_SOFT) {
                        add("Снуд надевается через голову: обхват меньше 56 см не налезет на голову взрослого, если полотно не тянется. Для ребёнка — нормально.")
                    }
                }
                ScarfItem.BLANKET -> {
                    if (i.widthCm < MIN_BLANKET_SIDE_SOFT || i.lengthCm < MIN_BLANKET_SIDE_SOFT) {
                        add("Плед меньше ${fmtCm(MIN_BLANKET_SIDE_SOFT)} см по стороне — это скорее салфетка или коврик.")
                    }
                }
            }
            if (i.item == ScarfItem.SNOOD && i.join == SnoodJoin.SEW) {
                add("Сшивая концы, не перекручивайте полосу: обе стороны должны лечь ровно.")
            }
            if (i.border != ScarfBorder.NONE) {
                add("Столбиков обвязки названо примерно: на глаз их проще выровнять, чем считать." +
                    if (p.ring || i.item == ScarfItem.SNOOD) "" else " На углах вяжите по 3 сбн в одну петлю.")
            }
            if (p.foundationChain > 300) {
                add("Цепочка длинная — посчитайте её по десяткам и отметьте каждые 50 в. п. маркером или ниткой.")
            }
        }
        return PatternResult(
            headline = "Наберите ${p.foundationChain} в. п.",
            summary = when {
                p.ring -> "и вяжите ${rowsWordS(p.rows, true)} по ${stitchesWord(p.stitchesAcross)} — получится кольцо " +
                    "${fmtCm(p.actualLengthCm)} см в обхвате и ${fmtCm(p.actualWidthCm)} см высотой."
                else -> "и вяжите ${rowsWordS(p.rows, false)} по ${stitchesWord(p.stitchesAcross)} — получится " +
                    "${fmtCm(p.actualWidthCm)}×${fmtCm(p.actualLengthCm)} см."
            },
            steps = describe(p),
            schematics = listOf(schematic(p)),
            tables = listOf(workTable(p), checkpointTable(p)),
            fabricAreaCm2 = area,
            notes = notes,
        )
    }

    private fun workTable(p: CrochetScarfPlan): RowTable {
        val i = p.input
        val st = i.stitch
        val unit = if (p.ring) "Круг" else "Ряд"
        val rows = mutableListOf<TableRow>()
        val first = if (p.ring) {
            if (st.liftCounts) "замкнуть цепочку в кольцо; ${st.liftChains} в. п. подъёма вместо столбика в первой в. п., в остальные ${p.stitchesAcross - 1} в. п. по 1 ${st.abbr}"
            else "замкнуть цепочку в кольцо; 1 в. п. подъёма, затем по 1 сбн в каждую в. п."
        } else {
            when (st) {
                CrochetStitch.SC -> "по 1 сбн в каждую в. п., начиная со 2-й от крючка"
                CrochetStitch.HDC -> "по 1 пссн в каждую в. п., начиная с 3-й от крючка (две пропущенные — первый пссн)"
                CrochetStitch.DC -> "по 1 ссн в каждую в. п., начиная с 4-й от крючка (три пропущенные — первый ссн)"
            }
        }
        rows += TableRow(listOf("1", first, "${p.stitchesAcross}"), row = 1)
        rows += if (p.rows == 2) {
            TableRow(listOf("2", rowText(st), "${p.stitchesAcross}"), row = 2)
        } else {
            TableRow(
                listOf("2–${p.rows}", rowText(st), "${p.stitchesAcross}"),
                row = 2,
            )
        }
        if (i.border != ScarfBorder.NONE) {
            rows += TableRow(
                listOf("Обвязка", "${i.border.rounds} ${plural(i.border.rounds, "круг", "круга", "кругов")} сбн по краю", "около ${p.borderStitches}"),
                highlight = true,
                row = p.rows + 1,
            )
        }
        return RowTable(
            title = "Ход работы",
            note = "Столбиков указано после ${if (p.ring) "каждого круга" else "каждого ряда"}. $unit 2 и все следующие вяжутся одинаково.",
            columns = listOf(unit, "Что делать", "Столбиков"),
            rows = rows,
        )
    }

    private fun rowText(st: CrochetStitch) =
        if (st.liftCounts) "${st.liftChains} в. п. подъёма (первый ${st.abbr}), первый столбик предыдущего ряда пропустить, " +
            "дальше по 1 ${st.abbr} в каждый"
        else "${st.liftChains} в. п. подъёма (не считается), по 1 ${st.abbr} в каждый столбик"

    private fun checkpointTable(p: CrochetScarfPlan) = RowTable(
        title = "Сверка по длине",
        note = if (p.ring) "Приложите работу к линейке: высота кольца должна совпасть." else "Приложите работу к линейке: на этом ряду длина должна совпасть.",
        columns = listOf(if (p.ring) "Высота" else "Длина", if (p.ring) "Круг" else "Ряд"),
        rows = p.checkpoints.map { (cm, r) -> TableRow(listOf("$cm см", "$r"), row = r) },
    )

    private fun schematic(p: CrochetScarfPlan): Schematic {
        val i = p.input
        val bt = i.border.rounds * 0.6
        // Снуд рисуем «развёрткой» лежа, шарф и плед — как они лежат вдоль.
        val xSize = if (i.item == ScarfItem.SNOOD) p.actualLengthCm else p.actualWidthCm
        val ySize = if (i.item == ScarfItem.SNOOD) p.actualWidthCm else p.actualLengthCm
        val regions = buildList {
            add(Region(rect(bt, bt, bt + xSize, bt + ySize), tone = 0))
            if (bt > 0) {
                add(Region(rect(0.0, 0.0, xSize + 2 * bt, bt), tone = 1))
                add(Region(rect(0.0, bt + ySize, xSize + 2 * bt, ySize + 2 * bt), tone = 1))
                if (i.item != ScarfItem.SNOOD) {
                    add(Region(rect(0.0, bt, bt, bt + ySize), tone = 1))
                    add(Region(rect(bt + xSize, bt, xSize + 2 * bt, bt + ySize), tone = 1))
                }
            }
        }
        val xLabel = if (p.ring || i.item == ScarfItem.SNOOD) "обхват ${fmtCm(xSize)} см · ${p.stitchesAcross} ст." else "${fmtCm(xSize)} см · ${p.stitchesAcross} ст."
        val yLabel = "${fmtCm(ySize)} см · ${p.rows} ${if (p.ring) "кр." else "р."}"
        return Schematic(
            title = if (i.item == ScarfItem.SNOOD) "Выкройка (развёртка снуда)" else "Выкройка",
            regions = regions,
            dims = listOf(
                Dim(yLabel, bt, bt + ySize, Axis.HEIGHT),
                Dim(xLabel, bt, bt + xSize, Axis.WIDTH),
            ),
            caption = when {
                i.item != ScarfItem.SNOOD -> if (bt > 0) "Светлая рамка — обвязка края." else null
                bt > 0 && p.ring -> "Снуд вяжется трубой. Светлые полосы сверху и снизу — обвязка двух краёв кольца."
                bt > 0 -> "Короткие стороны сшейте между собой — получится кольцо. Светлые полосы сверху и снизу — обвязка двух краёв."
                p.ring -> "Снуд вяжется трубой: левый и правый края сходятся сами."
                else -> "Короткие стороны сшейте между собой — получится кольцо."
            },
        )
    }

    private fun describe(p: CrochetScarfPlan): List<Step> {
        val i = p.input
        val st = i.stitch
        val ring = p.ring
        val unit = if (ring) "круг" else "ряд"
        val rowsTxt = rowsWordS(p.rows, ring)
        val lastRow = p.rows
        return buildList {
            add(
                Step(
                    "Что получится",
                    "${i.item.title} ${fmtCm(p.actualWidthCm)}×${fmtCm(p.actualLengthCm)} см: ${stitchesWord(p.stitchesAcross)} " +
                        "${if (ring) "в круге" else "в ряду"} и $rowsTxt, вяжете ${st.abbr}. Размер подгоняем под целое " +
                        "число столбиков и рядов, поэтому он может отличаться от заказанного на пару сантиметров.",
                    listOf("gauge", st.term),
                )
            )
            val liftTxt = when (st) {
                CrochetStitch.SC -> "Первый сбн вяжите во 2-ю в. п. от крючка (в. п., которая на крючке, не считается)."
                CrochetStitch.HDC -> "Первый пссн вяжите в 3-ю в. п. от крючка: две пропущенные в. п. заменят подъём."
                CrochetStitch.DC -> "Первый ссн вяжите в 4-ю в. п. от крючка: три пропущенные в. п. считаются первым ссн."
            }
            if (ring) {
                add(
                    Step(
                        "Цепочка и кольцо",
                        "Наберите ${p.foundationChain} в. п. — по одной на каждый столбик круга. Проверьте, что цепочка " +
                            "не перекручена, и замкните её в кольцо соединительным столбиком в первую в. п.",
                        listOf("cscarf_foundation", "ch", "cscarf_join_ring", "slst"),
                    )
                )
                add(
                    Step(
                        "Круг 1",
                        (if (st.liftCounts)
                            "Круг 1: ${st.liftChains} в. п. подъёма вместо столбика в первой в. п. цепочки, а в остальные " +
                                "${p.stitchesAcross - 1} в. п. — по 1 ${st.abbr}. Всего ${stitchesWord(p.stitchesAcross)} в круге. "
                        else
                            "Круг 1: 1 в. п. подъёма (она не считается), затем по 1 сбн в каждую в. п. цепочки — " +
                                "всего ${stitchesWord(p.stitchesAcross)} в круге. ") +
                            "Замкните круг соединительным столбиком в ${if (st.liftCounts) "верхнюю петлю подъёма" else "первый сбн"}.",
                        listOf("turning_ch", st.term, "slst"),
                    )
                )
                add(
                    Step(
                        "Остальные круги",
                        "Круги 2–$lastRow: ${if (st.liftCounts) "${st.liftChains} в. п. подъёма вместо первого ${st.abbr}, потом по 1 ${st.abbr} в каждый столбик предыдущего круга, начиная со второго" else "1 в. п. подъёма и по 1 сбн в каждый столбик предыдущего круга"}, " +
                            "${stitchesWord(p.stitchesAcross)} в круге. Работу не переворачивайте. " +
                            "Всего ${rowsWordS(p.rows, true)}, около ${fmtCm(p.actualWidthCm)} см.",
                        listOf("chat_round_join", st.term),
                    )
                )
            } else {
                add(
                    Step(
                        "Цепочка основы",
                        "Наберите ${p.foundationChain} в. п. Это ${p.stitchesAcross} " +
                            "${plural(p.stitchesAcross, "столбик", "столбика", "столбиков")} по ширине плюс " +
                            "${p.foundationChain - p.stitchesAcross} ${plural(p.foundationChain - p.stitchesAcross, "в. п.", "в. п.", "в. п.")} " +
                            "на подъём (первый столбик ряда ${if (st.liftCounts) "заменяют пропущенные в. п." else "вяжется во 2-ю в. п."}). Цепочку не затягивайте: она должна " +
                            "тянуться не меньше полотна.",
                        listOf("cscarf_foundation", "ch", "turning_ch"),
                    )
                )
                add(
                    Step(
                        "Ряд 1",
                        "Ряд 1: $liftTxt Дальше по 1 ${st.abbr} в каждую в. п. до конца — всего ${stitchesWord(p.stitchesAcross)} " +
                            "в ряду.",
                        listOf(st.term),
                    )
                )
                add(
                    Step(
                        "Остальные ряды",
                        "Ряды 2–$lastRow: переверните работу и вяжите ${st.liftChains} в. п. подъёма (" +
                            (if (st.liftCounts) "они считаются первым ${st.abbr}" else "они не считаются") + "), " +
                            (if (st.liftCounts) "Первый столбик предыдущего ряда пропустите (его заменил подъём), в остальные вяжите по 1 ${st.abbr}, " +
                                "последний — в верхнюю петлю подъёма предыдущего ряда. "
                            else "вяжите по 1 ${st.abbr} в каждый столбик предыдущего ряда. ") +
                            "В каждом ряду должно остаться ${stitchesWord(p.stitchesAcross)}. Всего $rowsTxt, около " +
                            "${fmtCm(p.actualLengthCm)} см. Сверяйтесь по таблице «Сверка по длине».",
                        listOf("cscarf_turn", "turning_ch", st.term),
                    )
                )
            }
            if (i.item == ScarfItem.SNOOD && !ring) {
                add(
                    Step(
                        "Замкнуть в кольцо",
                        "Положите короткие стороны друг на друга лицом к лицу и сшейте их или свяжите соединительными " +
                            "столбиками. Шов должен лечь по прямой, полоса не должна быть перекручена. " +
                            "Получится кольцо ${fmtCm(p.actualLengthCm)} см в обхвате.",
                        listOf("seam", "slst"),
                    )
                )
            }
            if (i.border != ScarfBorder.NONE) {
                val where = when {
                    ring || i.item == ScarfItem.SNOOD -> "по каждому из двух краёв кольца (углов нет)"
                    else -> "по всему краю полотна"
                }
                add(
                    Step(
                        "Обвязка",
                        "${i.border.rounds} ${plural(i.border.rounds, "круг", "круга", "кругов")} сбн $where: " +
                            (if (ring) "по 1 сбн в каждую петлю края. "
                            else "вдоль ряда ${when (st) { CrochetStitch.SC -> "по 1 сбн на ряд"; CrochetStitch.HDC -> "по 3 сбн на 2 ряда"; CrochetStitch.DC -> "по 2 сбн на ряд" }}, " +
                                "по торцам — по 1 сбн в петлю" +
                                (if (i.item == ScarfItem.SNOOD) ". " else ", в каждый угол — 3 сбн в одну петлю. ")) +
                            "На круг уйдёт около ${p.borderStitches} сбн${if (ring || i.item == ScarfItem.SNOOD) " на оба края вместе" else ""}. " +
                            "Закончите соединительным столбиком.",
                        listOf("cscarf_border", "sc", "slst"),
                    )
                )
            }
            add(
                Step(
                    "Завершение",
                    "Закрепите нить, спрячьте кончики и отпарьте изделие, слегка растянув до нужного размера. " +
                        "Размер после этого: ${fmtCm(p.actualWidthCm)}×${fmtCm(p.actualLengthCm)} см.",
                    listOf("chat_fasten", "ends", "blocking"),
                )
            )
        }
    }
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val CROCHET_SCARF_TERMS: List<Term> = listOf(
    Term(
        "cscarf_foundation", "Цепочка основы",
        "Первая цепочка из воздушных петель, с которой начинается полотно. Сколько в. п. — столько столбиков " +
            "поместится в ряду, плюс несколько в. п. на подъём. Вяжите её свободно, не затягивая."
    ),
    Term(
        "cscarf_turn", "Перевернуть работу",
        "В конце ряда полотно поворачивают на 180°, как страницу книги, и вяжут обратно. " +
            "Так ряды идут туда и обратно, а полотно не закручивается."
    ),
    Term(
        "cscarf_join_ring", "Замкнуть цепочку в кольцо",
        "Крючок вводят в первую в. п. цепочки и протягивают нить сразу через неё и петлю на крючке. " +
            "Перед этим убедитесь, что цепочка не перекручена: все «косички» должны смотреть в одну сторону."
    ),
    Term(
        "cscarf_border", "Обвязка края",
        "Один-два круга столбиков без накида вокруг готового полотна. Они выравнивают края, не дают им " +
            "закручиваться и придают изделию законченный вид. В углах вяжут по 3 столбика в одну петлю, " +
            "чтобы угол не стягивало."
    ),
)
