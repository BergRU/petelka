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
    val stitch: HatStitch,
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
    const val JOIN = "join"
    const val BORDER = "border"

    private const val MAX_SCARF_WIDTH = 40.0
    private const val MIN_SNOOD_LOOP = 40.0
    private const val MIN_BLANKET_SIDE = 40.0

    override val inputs = Inputs.crochetGauge("выбранным столбиком") + listOf(
        ChoiceInput(
            ITEM, "Изделие", "Что вяжем", ScarfItem.entries.map { Option(it.name, it.title) }, ScarfItem.SCARF.name,
        ),
        ChoiceInput(
            STITCH, "Изделие", "Каким столбиком", HatStitch.entries.map { Option(it.name, it.title) }, HatStitch.HDC.name,
            hint = "Сбн — плотное полотно, ссн — самое быстрое и мягкое. Образец для плотности вяжите тем же столбиком.",
            terms = listOf("sc", "hdc", "dc"),
        ),
        NumberInput(
            WIDTH, "Размер", "Ширина, см", "см", 3.0..250.0,
            missing = "Введите ширину полотна или выберите размер в списке.",
            outOfRange = "Ширина бывает от 3 до 250 см.",
            hint = "У шарфа и пледа — ширина. У снуда — его высота: на сколько он закроет шею.",
        ),
        NumberInput(
            LENGTH, "Размер", "Длина, см", "см", 20.0..300.0,
            missing = "Введите длину полотна или выберите размер в списке.",
            outOfRange = "Длина бывает от 20 до 300 см.",
            hint = "У шарфа и пледа — длина. У снуда — обхват по кругу, то есть длина всей петли.",
        ),
        ChoiceInput(
            JOIN, "Изделие", "Как замкнуть снуд", SnoodJoin.entries.map { Option(it.name, it.title) }, SnoodJoin.SEW.name,
            hint = "Только для снуда. Кольцом проще: шва нет, но работа идёт по кругу.",
            terms = listOf("cscarf_join_ring", "seam"),
        ),
        ChoiceInput(
            BORDER, "Изделие", "Обвязка края", ScarfBorder.entries.map { Option(it.name, it.title) }, ScarfBorder.NONE.name,
            hint = "Круги сбн вокруг края выравнивают его и не дают закручиваться.",
            terms = listOf("cscarf_border"),
        ),
    )

    override val example = mapOf(
        Inputs.STITCHES to "14", Inputs.ROWS to "11", ITEM to ScarfItem.SCARF.name, STITCH to HatStitch.HDC.name,
        WIDTH to "20", LENGTH to "150", JOIN to SnoodJoin.SEW.name, BORDER to ScarfBorder.ONE.name,
    )

    override val presetsLabel = "Подставить размер"

    // Размеры — ориентиры по привычным размерам готовых изделий (шарфы, хомуты, пледы), округлены.
    // Не взяты из одной таблицы: подгоняйте под себя. Детский плед 75×100 близок к размеру матраса
    // детской кроватки (60×120 см).
    override val presets = listOf(
        preset("Шарф взрослый 20×160", ScarfItem.SCARF, 20, 160),
        preset("Шарф узкий 12×140", ScarfItem.SCARF, 12, 140),
        preset("Шарф детский 15×110", ScarfItem.SCARF, 15, 110),
        preset("Снуд-хомут: высота 25, обхват 60", ScarfItem.SNOOD, 25, 60),
        preset("Снуд в два оборота: высота 28, обхват 120", ScarfItem.SNOOD, 28, 120),
        preset("Снуд детский: высота 20, обхват 50", ScarfItem.SNOOD, 20, 50),
        preset("Плед для коляски 75×90", ScarfItem.BLANKET, 75, 90),
        preset("Плед детский 90×110", ScarfItem.BLANKET, 90, 110),
        preset("Плед на диван 120×150", ScarfItem.BLANKET, 120, 150),
        preset("Плед односпальный 150×200", ScarfItem.BLANKET, 150, 200),
        preset("Плед двуспальный 180×220", ScarfItem.BLANKET, 180, 220),
    )

    private fun preset(title: String, item: ScarfItem, w: Int, l: Int) =
        Preset(title, mapOf(ITEM to item.name, WIDTH to "$w", LENGTH to "$l"))

    override fun compute(v: Values): Calc<PatternResult> {
        val input = CrochetScarfInput(
            v.gauge(), ScarfItem.valueOf(v.choice(ITEM)), HatStitch.valueOf(v.choice(STITCH)),
            v.num(WIDTH), v.num(LENGTH), SnoodJoin.valueOf(v.choice(JOIN)), ScarfBorder.valueOf(v.choice(BORDER)),
        )
        return when (val p = plan(input)) {
            is Calc.Ok -> Calc.Ok(result(p.value))
            is Calc.Invalid -> p
        }
    }

    /**
     * Расчёт. Столбиков в ширину W = round(ширина × петель/см). Цепочка основы = W + петли подъёма:
     * сбн — W+1 (первый столбик во 2-ю в. п.), пссн — W+2 (в 3-ю), ссн — W+2 (в 4-ю; три в. п. подъёма
     * считаются первым столбиком). Рядов R = round(длина × рядов/см). Снуд кольцом: цепочка = N = round(обхват × петель/см),
     * кругов = round(высота × рядов/см).
     */
    fun plan(input: CrochetScarfInput): Calc<CrochetScarfPlan> {
        val g = input.gauge
        val st = input.stitch
        val w = input.widthCm
        val l = input.lengthCm
        when (input.item) {
            ScarfItem.SCARF -> {
                if (w > MAX_SCARF_WIDTH) {
                    return invalid(GENERAL_ERROR, "Шарф шире ${fmtCm(MAX_SCARF_WIDTH)} см — это уже палантин или плед. Выберите «Плед» или сделайте шарф уже.")
                }
                if (l < 60) {
                    return invalid(GENERAL_ERROR, "Шарф короче 60 см не обернуть вокруг шеи. Увеличьте длину или выберите «Снуд».")
                }
            }
            ScarfItem.SNOOD -> {
                if (l < MIN_SNOOD_LOOP) {
                    return invalid(GENERAL_ERROR, "Обхват снуда меньше ${fmtCm(MIN_SNOOD_LOOP)} см не наденется. Для снуда в «Длина» введите обхват по кругу, например 60.")
                }
                if (w > 60) {
                    return invalid(GENERAL_ERROR, "Снуд выше 60 см получится как накидка. Для снуда в «Ширина» введите высоту, например 25.")
                }
            }
            ScarfItem.BLANKET -> {
                if (w < MIN_BLANKET_SIDE || l < MIN_BLANKET_SIDE) {
                    return invalid(GENERAL_ERROR, "Плед меньше ${fmtCm(MIN_BLANKET_SIDE)} см по стороне — это скорее салфетка или шарф. Увеличьте размер или выберите другое изделие.")
                }
            }
        }

        val ring = input.item == ScarfItem.SNOOD && input.join == SnoodJoin.RING
        // Снуд: полоса шириной «высота снуда» и длиной «обхват». Кольцом цепочка идёт по обхвату.
        val across = ((if (ring) l else w) * g.stitchesPerCm).roundToInt()
        val rows = ((if (ring) w else l) * g.rowsPerCm).roundToInt()
        if (across < 4) {
            return invalid(
                if (ring) LENGTH else WIDTH,
                "Получается меньше 4 столбиков в ряду. Возьмите пряжу потоньше или сделайте шире.",
            )
        }
        if (rows < 2) {
            return invalid(
                if (ring) WIDTH else LENGTH,
                "Получается меньше 2 рядов. Возьмите пряжу потоньше или сделайте длиннее.",
            )
        }
        val lift = if (st == HatStitch.SC) 1 else 2
        val chain = if (ring) across else across + lift
        val actualAcross = g.cmOfStitches(across)
        val actualRows = g.cmOfRows(rows)
        val (actualW, actualL) = when {
            ring -> actualRows to actualAcross
            input.item == ScarfItem.SNOOD -> actualAcross to actualRows
            else -> actualAcross to actualRows
        }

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
            if (i.item == ScarfItem.SNOOD && i.join == SnoodJoin.SEW) {
                add("Сшивая концы, не перекручивайте полосу: обе стороны должны лечь ровно.")
            }
            if (i.border != ScarfBorder.NONE) {
                add("Столбиков обвязки названо примерно: на глаз их проще выровнять, чем считать. Главное — на углах вязать по 3 сбн в одну петлю.")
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
            "замкнуть цепочку в кольцо, затем ${st.liftChains} в. п. подъёма и по 1 ${st.abbr} в каждую в. п."
        } else {
            when (st) {
                HatStitch.SC -> "по 1 сбн в каждую в. п., начиная со 2-й от крючка"
                HatStitch.HDC -> "по 1 пссн в каждую в. п., начиная с 3-й от крючка"
                HatStitch.DC -> "по 1 ссн в каждую в. п., начиная с 4-й от крючка"
            }
        }
        rows += TableRow(listOf("1", first, "${p.stitchesAcross}"), row = 1)
        rows += if (p.rows == 2) {
            TableRow(listOf("2", "${st.liftChains} в. п. подъёма, по 1 ${st.abbr} в каждый столбик", "${p.stitchesAcross}"), row = 2)
        } else {
            TableRow(
                listOf("2–${p.rows}", "${st.liftChains} в. п. подъёма, по 1 ${st.abbr} в каждый столбик", "${p.stitchesAcross}"),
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
                add(Region(rect(0.0, bt, bt, bt + ySize), tone = 1))
                add(Region(rect(bt + xSize, bt, xSize + 2 * bt, bt + ySize), tone = 1))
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
                        "${if (ring) "в круге" else "в ряду"} и $rowsTxt, вяжете ${st.abbr}. Цифры выходят чуть не " +
                        "круглыми, потому что делятся на размер петли.",
                    listOf("gauge", st.term),
                )
            )
            val liftTxt = when (st) {
                HatStitch.SC -> "Первый сбн вяжите во 2-ю в. п. от крючка (в. п., которая на крючке, не считается)."
                HatStitch.HDC -> "Первый пссн вяжите в 3-ю в. п. от крючка: две пропущенные в. п. заменят подъём."
                HatStitch.DC -> "Первый ссн вяжите в 4-ю в. п. от крючка: три пропущенные в. п. считаются первым ссн."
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
                        "Круг 1: ${st.liftChains} в. п. подъёма" +
                            (if (st.liftCounts) " (они заменяют первый ${st.abbr})" else "") +
                            ", затем по 1 ${st.abbr} в каждую в. п. цепочки — всего ${stitchesWord(p.stitchesAcross)} в круге. " +
                            "Замкните круг соединительным столбиком в ${if (st.liftCounts) "верхнюю петлю подъёма" else "первый сбн"}.",
                        listOf("turning_ch", st.term, "slst"),
                    )
                )
                add(
                    Step(
                        "Остальные круги",
                        "Круги 2–$lastRow: так же, по 1 ${st.abbr} в каждый столбик предыдущего круга, " +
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
                            "${p.foundationChain - p.stitchesAcross} в. п. на подъём. Цепочку не затягивайте: она должна " +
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
                            "вяжите по 1 ${st.abbr} в каждый столбик предыдущего ряда. " +
                            (if (st.liftCounts) "Последний ${st.abbr} ряда — в верхнюю петлю подъёма предыдущего ряда. " else "") +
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
                    ring || i.item == ScarfItem.SNOOD -> "по каждому из двух краёв кольца"
                    else -> "по всему краю полотна"
                }
                add(
                    Step(
                        "Обвязка",
                        "${i.border.rounds} ${plural(i.border.rounds, "круг", "круга", "кругов")} сбн $where: " +
                            "в каждую петлю — по 1 сбн, по боковым краям — ${when (st) { HatStitch.SC -> "по 1 сбн на ряд"; HatStitch.HDC -> "по 3 сбн на 2 ряда"; HatStitch.DC -> "по 2 сбн на ряд" }}, " +
                            "в каждый угол — 3 сбн в одну петлю. " +
                            "На круг уйдёт около ${p.borderStitches} сбн. Закончите соединительным столбиком.",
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
