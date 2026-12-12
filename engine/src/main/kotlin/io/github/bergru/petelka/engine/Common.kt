// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import kotlin.math.abs
import kotlin.math.roundToInt

/** Плотность вязания по образцу: сколько петель и рядов помещается в 10 см. */
data class Gauge(val stitchesPer10cm: Double, val rowsPer10cm: Double) {
    val stitchesPerCm: Double get() = stitchesPer10cm / 10.0
    val rowsPerCm: Double get() = rowsPer10cm / 10.0

    fun cmOfStitches(stitches: Int): Double = stitches / stitchesPerCm
    fun cmOfRows(rows: Int): Double = rows / rowsPerCm
    fun rowsFor(cm: Double): Int = (cm * rowsPerCm).roundToInt()
}

/** Поле ввода, к которому относится ошибка: интерфейс показывает текст прямо под ним. */
enum class Field { GAUGE_STITCHES, GAUGE_ROWS, HEAD, DEPTH, CUFF }

/** Итог расчёта: либо готовый план, либо список ошибок по полям. */
sealed interface Calc<out T> {
    data class Ok<T>(val value: T) : Calc<T>
    data class Invalid(val errors: Map<Field, String>) : Calc<Nothing>
}

/** Один шаг описания для вязальщицы. [terms] — ключи словаря [Glossary], которые стоит пояснить. */
data class Step(val title: String, val text: String, val terms: List<String> = emptyList())

internal fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
internal fun lcm(a: Int, b: Int): Int = a / gcd(a, b) * b

/** Ближайшее к [x] кратное [m], но не меньше самого [m]. */
internal fun roundToMultiple(x: Double, m: Int): Int = maxOf(m, (x / m).roundToInt() * m)

/** Разложить петли на [parts] спиц как можно ровнее: 61 на 4 → 16, 15, 15, 15. */
fun splitEvenly(total: Int, parts: Int): List<Int> =
    List(parts) { i -> total / parts + if (i < total % parts) 1 else 0 }

/** Сантиметры для людей: одна цифра после запятой, «,0» не пишем. 12.44 → «12,4», 10.0 → «10». */
fun fmtCm(x: Double): String {
    val tenths = (x * 10).roundToInt()
    val whole = tenths / 10
    val frac = abs(tenths % 10)
    return if (frac == 0) "$whole" else "$whole,$frac"
}

/** Русское склонение после числа: plural(5, "петля", "петли", "петель") → «петель». */
fun plural(n: Int, one: String, few: String, many: String): String {
    val n100 = abs(n) % 100
    val n10 = n100 % 10
    return when {
        n100 in 11..14 -> many
        n10 == 1 -> one
        n10 in 2..4 -> few
        else -> many
    }
}

fun stitchesWord(n: Int) = "$n ${plural(n, "петля", "петли", "петель")}"
fun rowsWord(n: Int) = "$n ${plural(n, "ряд", "ряда", "рядов")}"

/** Разбор числа из поля ввода: принимает и запятую, и точку. Пустое или мусор — null. */
fun parseNumber(text: String): Double? =
    text.trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()

/** Проверка числа на диапазон с понятными для новичка текстами. */
internal fun MutableMap<Field, String>.requireIn(
    field: Field,
    value: Double?,
    range: ClosedFloatingPointRange<Double>,
    missing: String,
    outOfRange: String,
) {
    when {
        value == null -> put(field, missing)
        value !in range -> put(field, outOfRange)
    }
}
