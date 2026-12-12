// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.Axis
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.Dim
import io.github.bergru.petelka.engine.Gauge
import io.github.bergru.petelka.engine.Pt
import io.github.bergru.petelka.engine.Region
import io.github.bergru.petelka.engine.RowTable
import io.github.bergru.petelka.engine.Schematic
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.rect
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.splitEvenly
import io.github.bergru.petelka.engine.stitchesWord
import kotlin.math.roundToInt

/*
 * Общая часть свитеров, которые вяжутся сверху вниз по кругу (реглан и круглая кокетка):
 * мерки, проверка сочетаний, корпус от подмышек вниз, рукава с убавками, выкройки и таблицы.
 *
 * Формулы:
 *  - обхват изделия = мерка груди x (1 + запас), половина в петлях H = round(обхват x петель/см / 2);
 *  - ряды сверху вниз: резинка горловины, потом кокетка/реглан до глубины проймы;
 *  - убавки рукава равномерно: i-я из d убавок идёт в ряду floor((2i-1) x N / 2d) + 1 из N рядов.
 */

/** Мерки для свитера сверху (реглан, кокетка). */
internal data class TopDownIn(
    val gauge: Gauge,
    val chestCm: Double,
    val ease: Ease,
    val lengthCm: Double,
    val armholeCm: Double,
    val neckCm: Double,
    val sleeveCm: Double,
    val bicepsCm: Double,
    val wristCm: Double,
)

/** Рассчитанные общие величины. Петли — целые, ряды — целые. */
internal data class TopDownMeasures(
    val inp: TopDownIn,
    val chestFinCm: Double,
    val bicepsFinCm: Double,
    /** Половина обхвата груди в петлях: столько петель на переде (и на спинке) с подрезом. */
    val half: Int,
    /** Обхват рукава у подмышки в петлях. */
    val biceps: Int,
    /** Набор горловины, чётное число (резинка 1x1). */
    val neckSt: Int,
    val neckRibRows: Int,
    /** Глубина проймы в рядах: сюда входят резинка горловины и кокетка. */
    val depthRows: Int,
    val hemCm: Double,
    val hemRows: Int,
    val straightRows: Int,
    val cuffCm: Double,
    val cuffRows: Int,
    val wristTarget: Int,
) {
    val gauge: Gauge get() = inp.gauge
}

internal const val NECK_RIB_CM = 2.0

/** Опорные точки: обхват груди ребёнка -> обхват головы (по возрастным значениям HEAD_SIZES, см). */
private val HEAD_BY_CHEST = listOf(
    40.0 to 42.0, 50.0 to 46.0, 54.0 to 48.0, 58.0 to 50.0, 62.0 to 52.0,
    66.0 to 53.0, 72.0 to 54.0, 78.0 to 55.0, 84.0 to 56.0,
)

/** Примерный обхват головы по обхвату груди: у взрослых 56 см, у детей по таблице возрастов. */
internal fun headEstimateCm(chestCm: Double): Double {
    if (chestCm <= HEAD_BY_CHEST.first().first) return HEAD_BY_CHEST.first().second
    if (chestCm >= HEAD_BY_CHEST.last().first) return HEAD_BY_CHEST.last().second
    val (a, b) = HEAD_BY_CHEST.zipWithNext().first { chestCm <= it.second.first }
    return a.second + (b.second - a.second) * (chestCm - a.first) / (b.first - a.first)
}

/** Горловина не уже обхвата головы минус растяжение резинки (8 см): у взрослых не меньше 48 см. */
internal fun minNeckCm(chestCm: Double): Double = headEstimateCm(chestCm) - 8.0

/** Совет про пройму и посадку: для свободных фасонов пройму лучше делать глубже. */
internal fun easeNote(ease: Ease, armholeCm: Double): String? =
    if (ease == Ease.LOOSE || ease == Ease.OVERSIZE) {
        "Для фасона «${ease.title}» пройму лучше делать на 1–3 см глубже, чем ${fmtCm(armholeCm)} см: " +
            "иначе рукава будут тянуть корпус вверх. Можно изменить глубину проймы и пересчитать."
    } else {
        null
    }

internal const val RIB_NEEDLE_TIP = "Резинку вяжите спицами на 1–2 номера меньше, чем основную часть: она получится плотнее и аккуратнее."

/** Ближайшее чётное, не меньше 2. */
internal fun evenNear(x: Double): Int = maxOf(2, (x / 2).roundToInt() * 2)

/** Ближайшее нечётное, не меньше 1. */
internal fun oddNear(x: Double): Int {
    val r = x.roundToInt()
    return maxOf(1, if (r % 2 != 0) r else if (x >= r) r + 1 else r - 1)
}

/** [count] номеров рядов из 1..[total], равномерно. Номера строго растут, если count <= total. */
internal fun evenRows(total: Int, count: Int): List<Int> = List(count) { i -> ((2 * (i + 1) - 1) * total) / (2 * count) + 1 }

internal fun timesWord(n: Int) = "$n ${plural(n, "раз", "раза", "раз")}"

/**
 * Как распределить [a] прибавок по кругу из [n] петель: «провяжите 7, прибавка» несколько раз,
 * потом «провяжите 6, прибавка» остальные разы. Сумма провязанных петель ровно [n].
 */
internal fun spreadText(n: Int, a: Int): String {
    val segs = splitEvenly(n, a)
    val big = segs.count { it == segs.first() }
    val small = a - big
    val first = "(провяжите ${segs.first()}, прибавка из протяжки) ${timesWord(big)}"
    return if (small == 0) first else "$first, затем (провяжите ${segs.last()}, прибавка из протяжки) ${timesWord(small)}"
}

/** Площадь трубчатого полотна по числу петель в каждом круге, см². */
internal fun areaOf(g: Gauge, counts: List<Int>): Double = counts.sum() / g.stitchesPerCm / g.rowsPerCm

/** Как рукав сужается от подмышки до запястья. Ряды рукава считаются с 1 после соединения в круг. */
internal data class SleeveDown(
    val startSt: Int,
    val mainRows: Int,
    val decRows: List<Int>,
    val endSt: Int,
    val cuffSt: Int,
    val cuffRows: Int,
) {
    val totalRows: Int get() = mainRows + cuffRows
}

/** Проверки сочетаний мерок и общие величины. Ошибки привязаны к полям. */
internal fun measure(i: TopDownIn): Calc<TopDownMeasures> {
    val g = i.gauge
    val errors = linkedMapOf<String, String>()
    val chestFin = i.chestCm * (1 + i.ease.chestPct)
    val bicepsFin = i.bicepsCm * (1 + i.ease.sleevePct)
    if (i.wristCm > i.bicepsCm) {
        errors[SweaterFields.WRIST] = "Запястье не может быть шире плеча. Проверьте обе мерки."
    }
    if (i.sleeveCm > i.lengthCm * 1.2) {
        errors[SweaterFields.SLEEVE] = "Рукав выходит длиннее самого свитера (${fmtCm(i.sleeveCm)} см против " +
            "${fmtCm(i.lengthCm)} см). Проверьте длину рукава: мерьте от подмышки, а не от плеча."
    }
    if (i.armholeCm >= i.lengthCm) {
        errors[SweaterFields.ARMHOLE] = "Пройма не может быть глубже всего свитера. Уменьшите глубину проймы."
    }
    if (i.neckCm > chestFin * 0.85) {
        errors[SweaterFields.NECK] = "Горловина (${fmtCm(i.neckCm)} см) почти как весь обхват свитера " +
            "(${fmtCm(chestFin)} см). Уменьшите горловину или выберите более свободный фасон."
    }
    val minNeck = minNeckCm(i.chestCm)
    if (i.neckCm < minNeck - 0.01 && !errors.containsKey(SweaterFields.NECK)) {
        errors[SweaterFields.NECK] = "Горловина ${fmtCm(i.neckCm)} см слишком узкая: голова не пролезет. " +
            "Для такого размера нужно не меньше ${fmtCm(minNeck)} см (обхват головы около ${fmtCm(headEstimateCm(i.chestCm))} см, " +
            "резинка растягивается примерно на 8 см). Увеличьте горловину; для ребёнка измерьте обхват головы."
    }
    val hemCm = (i.lengthCm * 0.08).coerceIn(2.5, 6.0)
    if (i.armholeCm < i.lengthCm && i.lengthCm - i.armholeCm - hemCm < 0) {
        errors[SweaterFields.LENGTH] = "Свитер слишком короткий: пройма ${fmtCm(i.armholeCm)} см и резинка " +
            "${fmtCm(hemCm)} см уже занимают всю длину. Увеличьте длину или уменьшите глубину проймы."
    }
    if (errors.isNotEmpty()) return Calc.Invalid(errors)

    val cuffCm = (i.sleeveCm * 0.12).coerceIn(2.5, 7.0)
    val m = TopDownMeasures(
        inp = i,
        chestFinCm = chestFin,
        bicepsFinCm = bicepsFin,
        half = (chestFin * g.stitchesPerCm / 2).roundToInt(),
        biceps = (bicepsFin * g.stitchesPerCm).roundToInt(),
        neckSt = evenNear(i.neckCm * g.stitchesPerCm),
        neckRibRows = maxOf(2, g.rowsFor(NECK_RIB_CM)),
        depthRows = g.rowsFor(i.armholeCm),
        hemCm = hemCm,
        hemRows = maxOf(2, g.rowsFor(hemCm)),
        straightRows = maxOf(0, g.rowsFor(i.lengthCm - i.armholeCm - hemCm)),
        cuffCm = cuffCm,
        cuffRows = maxOf(2, g.rowsFor(cuffCm)),
        wristTarget = (i.wristCm * 1.2 * g.stitchesPerCm).roundToInt(),
    )
    return Calc.Ok(m)
}

/** Рукав от подмышки до манжеты: равномерные убавки по два петли за ряд убавок. */
internal fun planSleeveDown(m: TopDownMeasures, startSt: Int): Calc<SleeveDown> {
    val mainRows = m.gauge.rowsFor(m.inp.sleeveCm - m.cuffCm)
    if (mainRows < 6) {
        return io.github.bergru.petelka.engine.invalid(
            SweaterFields.SLEEVE,
            "Рукав слишком короткий для манжеты ${fmtCm(m.cuffCm)} см. Увеличьте длину рукава.",
        )
    }
    val d = maxOf(0, ((startSt - m.wristTarget) / 2.0).roundToInt())
    if (d > mainRows / 2) {
        return io.github.bergru.petelka.engine.invalid(
            SweaterFields.SLEEVE,
            "Рукав слишком короткий, чтобы сузиться от ${fmtCm(m.bicepsFinCm)} см до запястья " +
                "(нужно $d убавок на ${rowsWord(mainRows)}). Увеличьте длину рукава или уменьшите обхват плеча.",
        )
    }
    val end = startSt - 2 * d
    return Calc.Ok(
        SleeveDown(
            startSt = startSt, mainRows = mainRows, decRows = evenRows(mainRows, d), endSt = end,
            cuffSt = if (end % 2 == 0) end else end - 1, cuffRows = m.cuffRows,
        )
    )
}

internal fun sleeveCounts(sd: SleeveDown): List<Int> {
    var n = sd.startSt
    val rows = ArrayList<Int>()
    for (r in 1..sd.mainRows) {
        if (r in sd.decRows) n -= 2
        rows.add(n)
    }
    repeat(sd.cuffRows) { rows.add(sd.cuffSt) }
    return rows
}

internal fun sleeveTable(sd: SleeveDown): RowTable? {
    if (sd.decRows.isEmpty()) return null
    var n = sd.startSt
    return RowTable(
        title = "Убавки рукава (ряды считаются с первого круга рукава)",
        note = "Строки с убавками выделены. Остальные ряды рукава вяжутся без убавок.",
        columns = listOf("Ряд рукава", "Убавить", "Петель"),
        rows = sd.decRows.map { r ->
            n -= 2
            TableRow(listOf("$r", "−2", "$n"), highlight = true, row = r)
        },
    )
}

/** Корпус от подмышек вниз: гладь и резинка. [firstRow] — номер круга разделения (он же первый круг корпуса). */
internal fun bodySteps(m: TopDownMeasures, firstRow: Int, bodySt: Int): List<Step> {
    val g = m.gauge
    val hemFrom = firstRow + m.straightRows
    val hemTo = hemFrom + m.hemRows - 1
    return buildList {
        if (m.straightRows > 0) {
            add(
                Step(
                    "Корпус до резинки",
                    "Ряды $firstRow–${firstRow + m.straightRows - 1}: вяжите лицевой гладью по кругу, " +
                        "${stitchesWord(bodySt)} на спицах. Всего ${rowsWord(m.straightRows)} " +
                        "(около ${fmtCm(g.cmOfRows(m.straightRows))} см). Если хотите длиннее или короче — " +
                        "примерьте и вяжите, сколько нужно: потом останется только резинка.",
                    listOf("stockinette", "knit"),
                )
            )
        }
        add(
            Step(
                "Резинка внизу",
                "Ряды $hemFrom–$hemTo: резинка 1×1 (одна лицевая, одна изнаночная), ${rowsWord(m.hemRows)} " +
                    "(около ${fmtCm(m.hemCm)} см). $RIB_NEEDLE_TIP Закройте петли свободно, в рисунке резинки.",
                listOf("rib1", "bind_off"),
            )
        )
    }
}

/** Рукав: соединение, убавки и манжета. [u] — число петель подреза, [first] — что вязать (описание набора). */
internal fun sleeveSteps(m: TopDownMeasures, sd: SleeveDown, u: Int, keptStitches: Int): List<Step> {
    val g = m.gauge
    val decText = when {
        sd.decRows.isEmpty() -> "Убавок нет: рукав вяжется прямо."
        else -> {
            val gap = sd.mainRows / sd.decRows.size
            val rowsList = if (sd.decRows.size <= 24) " Это ряды ${sd.decRows.joinToString(", ")}." else " Все ряды — в таблице ниже."
            "Ряды 1–${sd.mainRows}: вяжите лицевой гладью. Убавляйте ${timesWord(sd.decRows.size)}, примерно через " +
                "каждые $gap ${plural(gap, "ряд", "ряда", "рядов")}.$rowsList В ряду убавки: провяжите 1 лицевую, " +
                "две вместе с наклоном влево, лицевыми до последних 3 петель, две вместе лицевой, 1 лицевая. " +
                "За ряд уходит 2 петли. К концу останется ${stitchesWord(sd.endSt)}."
        }
    }
    val cuffFrom = sd.mainRows + 1
    val cuffTo = sd.mainRows + sd.cuffRows
    val fix = if (sd.cuffSt != sd.endSt) " В первом круге манжеты убавьте 1 петлю, чтобы петель стало чётное число (${sd.cuffSt})." else ""
    return listOf(
        Step(
            "Рукав: соединение",
            "Возьмите петли рукава ($keptStitches) с нити или булавки на спицы. Поднимите по краю подреза ещё " +
                "${stitchesWord(u)} (под мышкой, между корпусом и рукавом: спица входит под крайние петли подреза), " +
                "всего ${stitchesWord(sd.startSt)}. " +
                "Нить присоедините в середине подмышки — там начинается каждый круг рукава. " +
                "Вяжите на чулочных спицах или на круговых для рукавов; поставьте маркер начала круга.",
            listOf("holder", "pick_up", "dpn", "marker", "underarm"),
        ),
        Step("Рукав: убавки", decText, listOf("ssk", "k2tog", "stockinette")),
        Step(
            "Манжета",
            "Ряды $cuffFrom–$cuffTo: резинка 1×1, ${rowsWord(sd.cuffRows)} (около ${fmtCm(m.cuffCm)} см).$fix " +
                "$RIB_NEEDLE_TIP Закройте петли свободно, в рисунке резинки. Второй рукав свяжите так же.",
            listOf("rib1", "bind_off"),
        ),
    )
}

internal fun finishStep(): Step = Step(
    "Отделка",
    "Подберите нить под мышкой — зашейте маленькие дырочки на стыке корпуса и рукава, спрячьте все кончики " +
        "нитей и проведите влажно-тепловую обработку. Свитер готов.",
    listOf("ends", "blocking"),
)

/** Выкройка корпуса (перед или спинка) для свитера сверху. [topCm] — ширина верха у горловины. */
internal fun bodySchematic(m: TopDownMeasures, frontStitches: Int, topCm: Double, yokeCm: Double, caption: String): Schematic {
    val g = m.gauge
    val wCm = frontStitches / g.stitchesPerCm
    val hemH = g.cmOfRows(m.hemRows)
    val strH = g.cmOfRows(m.straightRows)
    val y1 = hemH + strH
    val y2 = y1 + yokeCm
    val x0 = (wCm - topCm) / 2
    return Schematic(
        title = "Выкройка: корпус (перед или спинка)",
        regions = listOfNotNull(
            Region(rect(0.0, 0.0, wCm, hemH), tone = 1),
            if (m.straightRows > 0) Region(rect(0.0, hemH, wCm, y1), tone = 0) else null,
            Region(listOf(Pt(0.0, y1), Pt(wCm, y1), Pt(x0 + topCm, y2), Pt(x0, y2)), tone = 0),
        ),
        dims = listOf(
            Dim("резинка ${fmtCm(m.hemCm)} см · ${m.hemRows} р.", 0.0, hemH, Axis.HEIGHT),
            Dim("корпус ${fmtCm(g.cmOfRows(m.straightRows))} см · ${m.straightRows} р.", hemH, y1, Axis.HEIGHT),
            Dim("пройма ${fmtCm(yokeCm)} см", y1, y2, Axis.HEIGHT),
            Dim("${fmtCm(wCm)} см · $frontStitches п. на перед", 0.0, wCm, Axis.WIDTH),
        ),
        caption = caption,
    )
}

/** Выкройка рукава: манжета, сужение и верх по линии кокетки. */
internal fun sleeveSchematic(m: TopDownMeasures, sd: SleeveDown, topCm: Double, yokeCm: Double): Schematic {
    val g = m.gauge
    val wTop = sd.startSt / g.stitchesPerCm
    val wCuff = sd.cuffSt / g.stitchesPerCm
    val wEnd = sd.endSt / g.stitchesPerCm
    val cx = wTop / 2
    val cuffH = g.cmOfRows(sd.cuffRows)
    val mainH = g.cmOfRows(sd.mainRows)
    val y1 = cuffH
    val y2 = cuffH + mainH
    val y3 = y2 + yokeCm
    return Schematic(
        title = "Выкройка: рукав",
        regions = listOf(
            Region(rect(cx - wCuff / 2, 0.0, cx + wCuff / 2, cuffH), tone = 1),
            Region(listOf(Pt(cx - wEnd / 2, y1), Pt(cx + wEnd / 2, y1), Pt(cx + wTop / 2, y2), Pt(cx - wTop / 2, y2)), tone = 0),
            Region(listOf(Pt(cx - wTop / 2, y2), Pt(cx + wTop / 2, y2), Pt(cx + topCm / 2, y3), Pt(cx - topCm / 2, y3)), tone = 0),
        ),
        dims = listOf(
            Dim("манжета ${fmtCm(m.cuffCm)} см · ${sd.cuffRows} р.", 0.0, y1, Axis.HEIGHT),
            Dim("рукав ${fmtCm(mainH)} см · ${sd.mainRows} р.", y1, y2, Axis.HEIGHT),
            Dim("до плеча ${fmtCm(yokeCm)} см", y2, y3, Axis.HEIGHT),
            Dim("${fmtCm(wTop)} см · ${sd.startSt} п. у подмышки", 0.0, wTop, Axis.WIDTH),
        ),
        caption = "Рукав показан вместе с частью у плеча. Вяжется по кругу, шва нет.",
    )
}
