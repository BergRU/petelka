// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.RowTable
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.engine.fmtCm
import kotlin.math.roundToInt

/**
 * Ориентировочные мерки стопы по российскому размеру обуви. Нужны, когда мерку снять не у кого.
 * [lengthCm] — длина стопы от пятки до кончика большого пальца, [girthCm] — обхват стопы
 * по самой широкой части (над пальцами, у основания мизинца).
 *
 * Источник: собственная аппроксимация по распространённым российским размерным таблицам обуви.
 * Российский размер шагает на 2/3 см (штихмасс), поэтому длина стопы ≈ размер × 0,667 − поправка:
 * 0,7 см до размера 28 и 1,3 см с размера 40, между ними поправка растёт плавно. Обхват ≈ 0,95 длины у детей
 * и 0,92 длины у взрослых, между 28 и 40 размерами коэффициент тоже плавно меняется. Всё округлено до 0,5 см,
 * значения растут с размером без повторов. Живая мерка всегда точнее.
 */
data class FootSize(val shoe: Int, val lengthCm: Double, val girthCm: Double) {
    val title: String get() = "${if (shoe <= 34) "Детский" else "Взрослый"} $shoe — стопа ${fmtCm(lengthCm)} см"
}

private fun round05(x: Double) = (x * 2).roundToInt() / 2.0

/** Плавный переход от детских значений (размер 28 и меньше) к взрослым (40 и больше): без скачков между 34 и 35. */
private fun blend(size: Int, kid: Double, adult: Double): Double =
    kid + (adult - kid) * ((size - 28) / 12.0).coerceIn(0.0, 1.0)

private fun footSize(shoe: Int): FootSize {
    val length = round05(shoe * 2.0 / 3.0 - blend(shoe, 0.7, 1.3))
    return FootSize(shoe, length, round05(length * blend(shoe, 0.95, 0.92)))
}

val FOOT_SIZES: List<FootSize> =
    (listOf(16, 18, 20, 22, 24, 26, 28, 30, 32, 34) + (35..46)).map(::footSize)
        // Округление до 0,5 см может склеить соседние значения обхвата: сдвигаем на шаг, чтобы таблица росла.
        .fold(emptyList()) { acc, s ->
            val prev = acc.lastOrNull()
            acc + if (prev != null && s.girthCm <= prev.girthCm) s.copy(girthCm = prev.girthCm + 0.5) else s
        }

/**
 * Ориентировочные мерки кисти. [palmCm] — обхват ладони по косточкам у основания пальцев
 * (большой палец не входит), [lengthCm] — от запястной косточки до кончика среднего пальца,
 * [thumbCm] — длина большого пальца от развилки с указательным до кончика.
 *
 * Источник: средние значения по общеупотребительным таблицам размеров перчаток и варежек
 * (детские — по возрасту, взрослые — по размеру перчаток); округлено до 0,5 см.
 */
data class HandSize(val title: String, val palmCm: Double, val lengthCm: Double, val thumbCm: Double)

val HAND_SIZES: List<HandSize> = listOf(
    HandSize("6–12 месяцев", 11.0, 9.5, 3.0),
    HandSize("1–2 года", 12.0, 10.5, 3.5),
    HandSize("2–3 года", 13.0, 11.5, 4.0),
    HandSize("3–5 лет", 14.0, 13.0, 4.5),
    HandSize("6–9 лет", 15.5, 15.0, 5.5),
    HandSize("10–14 лет", 17.0, 17.0, 6.0),
    HandSize("Женские S", 17.5, 17.5, 6.0),
    HandSize("Женские M", 19.0, 18.5, 6.5),
    HandSize("Женские L", 20.5, 19.5, 7.0),
    HandSize("Мужские M", 21.5, 20.5, 7.5),
    HandSize("Мужские L", 23.0, 21.5, 8.0),
    HandSize("Мужские XL", 24.5, 22.0, 8.0),
)

/** Один круг верха: [change] — на сколько меняется число петель (отрицательное — убавка), [stitches] — петель после круга. */
data class TipStep(val index: Int, val change: Int, val stitches: Int)

/** Ленточный верх (мысок носка, верх варежки, кончик пальца): убавки [perRound] петель, сначала через круг, потом в каждом. */
data class TipPlan(val start: Int, val perRound: Int, val steps: List<TipStep>, val spaced: Int) {
    val rows: Int get() = steps.size
    val decreaseRounds: Int get() = steps.count { it.change != 0 }
    val finalStitches: Int get() = steps.lastOrNull()?.stitches ?: start
}

object Tips {
    /**
     * [minFinal] — меньше скольки петель не оставлять; осталось будет от [minFinal] до [minFinal]+[perRound]−1.
     * [targetRows] — желаемая высота верха в рядах: убавки через круг добавляются, пока она не достигнута.
     */
    fun plan(start: Int, minFinal: Int, perRound: Int, targetRows: Int): TipPlan {
        val n = maxOf(0, (start - minFinal) / perRound)
        val spaced = if (n == 0) 0 else (targetRows - n).coerceIn(0, n - 1)
        val steps = ArrayList<TipStep>()
        var left = start
        for (i in 0 until n) {
            left -= perRound
            steps += TipStep(steps.size + 1, -perRound, left)
            if (i < spaced) steps += TipStep(steps.size + 1, 0, left)
        }
        return TipPlan(start, perRound, steps, spaced)
    }

    /** Таблица верха; номера рядов — от [firstRow]. */
    fun table(title: String, note: String?, plan: TipPlan, firstRow: Int, rowWord: String = "Ряд"): RowTable =
        RowTable(
            title, note, listOf(rowWord, "Убавить", "Петель"),
            plan.steps.map {
                TableRow(
                    listOf("${firstRow + it.index - 1}", if (it.change != 0) "−${-it.change}" else "—", "${it.stitches}"),
                    highlight = it.change != 0,
                    row = firstRow + it.index - 1,
                )
            },
        )
}

/** «Ряд 40» или «Ряды 40–45»; для кругов пальца — [one] = «Круг», [many] = «Круги». */
internal fun rowRange(from: Int, to: Int, one: String = "Ряд", many: String = "Ряды"): String =
    if (from == to) "$one $from" else "$many $from–$to"
