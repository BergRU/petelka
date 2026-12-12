// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.chart

import io.github.bergru.petelka.engine.plural

/** Чем вяжем: спицами или крючком. [code] — буква для сохранения схемы в строку. */
enum class Technique(val title: String, val code: Char) {
    KNIT("Спицы", 'K'),
    CROCHET("Крючок", 'C'),
}

/** Как вяжем: по кругу (все ряды с лица) или поворотными рядами (туда и обратно). */
enum class Mode(val title: String, val code: Char) {
    ROUND("По кругу", 'R'),
    FLAT("Поворотными рядами", 'F'),
}

/**
 * Простая линия знака. Координаты внутри клетки: x от 0 до ширины знака (клетка = 1),
 * y от 0 (верх клетки) до 1 (низ). Приложение рисует знак по этим фигурам любого размера.
 */
sealed interface Shape {
    data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : Shape
    data class Circle(val cx: Float, val cy: Float, val r: Float, val filled: Boolean) : Shape
    data class Box(val x: Float, val y: Float, val w: Float, val h: Float, val filled: Boolean) : Shape
}

/**
 * Как знак звучит в тексте ряда. Для обычных петель число идёт впереди («3 лиц.»),
 * для длинных названий — после («2 вместе лиц. (наклон вправо) ×3»).
 */
class Phrase(
    val one: String,
    val few: String = one,
    val many: String = few,
    val numberFirst: Boolean = true,
) {
    fun of(n: Int): String = when {
        n == 1 -> one
        numberFirst -> "$n ${plural(n, one, few, many)}"
        else -> "$one ×$n"
    }
}

/**
 * Условный знак схемы. [width] > 1 — знак занимает несколько клеток подряд (коса).
 * [rs] — как читать знак на лицевой стороне и при вязании по кругу, [ws] — на изнаночном ряду
 * (при вязании «туда и обратно» схема читается «с изнанки»: лицевая становится изнаночной и т. д.).
 * [consumes] и [produces] — сколько петель знак берёт из предыдущего ряда и сколько даёт.
 * [termKey] — ключ словаря с подробным объяснением приёма.
 */
class ChartSymbol(
    val id: String,
    val technique: Technique?,
    val title: String,
    val explain: String,
    val rs: Phrase,
    val ws: Phrase = rs,
    val width: Int = 1,
    val shapes: List<Shape> = emptyList(),
    val consumes: Int = 1,
    val produces: Int = 1,
    val termKey: String? = null,
)

/** Каталог условных знаков. Ключ [ChartSymbol.id] короткий: он же хранится в сохранённой схеме. */
object ChartSymbols {
    /** Служебная клетка: продолжение косы. В палитре её нет. */
    const val CONT = "~"
    const val NOSTITCH = "x"

    private fun line(a: Float, b: Float, c: Float, d: Float) = Shape.Line(a, b, c, d)

    private val noStitch = ChartSymbol(
        NOSTITCH, null, "Нет петли",
        "Серая клетка: петли здесь нет (её съела убавка или она ещё не появилась). Ничего не вяжите, просто пропустите клетку.",
        Phrase("пропуск", "пропуска", "пропусков"),
        shapes = listOf(Shape.Box(0f, 0f, 1f, 1f, filled = true)),
        consumes = 0, produces = 0, termKey = "no_stitch",
    )

    val knit: List<ChartSymbol> = listOf(
        ChartSymbol(
            "k", Technique.KNIT, "Лицевая",
            "Обычная лицевая петля. Клетка остаётся пустой. В изнаночном ряду такая клетка вяжется изнаночной петлёй.",
            Phrase("лиц."), Phrase("изн."), termKey = "knit",
        ),
        ChartSymbol(
            "p", Technique.KNIT, "Изнаночная",
            "Изнаночная петля, на схеме — точка. В изнаночном ряду такая клетка вяжется лицевой.",
            Phrase("изн."), Phrase("лиц."),
            shapes = listOf(Shape.Circle(0.5f, 0.5f, 0.12f, filled = true)), termKey = "purl",
        ),
        ChartSymbol(
            "yo", Technique.KNIT, "Накид",
            "Накид: нитка перекидывается через спицу и становится новой петлёй с дырочкой. Петля в предыдущем ряду не нужна.",
            Phrase("накид", "накида", "накидов"),
            shapes = listOf(Shape.Circle(0.5f, 0.5f, 0.22f, filled = false)),
            consumes = 0, produces = 1, termKey = "yo",
        ),
        ChartSymbol(
            "k2", Technique.KNIT, "2 вместе лицевой, наклон вправо",
            "Две петли провязываются вместе лицевой, получается одна петля. Узор наклоняется вправо.",
            Phrase("2 вместе лиц. (наклон вправо)", numberFirst = false),
            Phrase("2 вместе изн.", numberFirst = false),
            shapes = listOf(line(0.2f, 0.9f, 0.8f, 0.1f)),
            consumes = 2, produces = 1, termKey = "k2tog",
        ),
        ChartSymbol(
            "ssk", Technique.KNIT, "2 вместе с наклоном влево",
            "Две петли снимаются по одной, как лицевые, и провязываются вместе за заднюю стенку, получается одна петля. Узор наклоняется влево.",
            Phrase("2 вместе с наклоном влево", numberFirst = false),
            Phrase("2 вместе изн. за заднюю стенку", numberFirst = false),
            shapes = listOf(line(0.2f, 0.1f, 0.8f, 0.9f)),
            consumes = 2, produces = 1, termKey = "ssk",
        ),
        ChartSymbol(
            "k3", Technique.KNIT, "3 вместе",
            "Три петли провязываются вместе, остаётся одна. Две петли убавляются за один раз.",
            Phrase("3 вместе лиц.", numberFirst = false),
            Phrase("3 вместе изн.", numberFirst = false),
            shapes = listOf(line(0.15f, 0.9f, 0.5f, 0.1f), line(0.85f, 0.9f, 0.5f, 0.1f)),
            consumes = 3, produces = 1, termKey = "k3tog",
        ),
        ChartSymbol(
            "kt", Technique.KNIT, "Лицевая скрещённая",
            "Лицевая петля, провязанная за заднюю стенку: она закручивается и выглядит туже и чётче.",
            Phrase("лиц. скрещённая", numberFirst = false),
            Phrase("изн. скрещённая", numberFirst = false),
            shapes = listOf(line(0.5f, 0.1f, 0.5f, 0.9f), line(0.3f, 0.75f, 0.7f, 0.75f)),
            termKey = "ktbl",
        ),
        noStitch,
        ChartSymbol(
            "cr", Technique.KNIT, "Коса 2×2 вправо",
            "Занимает 4 клетки в ряд. Первые 2 петли снимите на дополнительную спицу и оставьте за работой, " +
                "свяжите следующие 2 лицевыми, потом 2 петли с дополнительной спицы. Верхняя линия знака идёт вверх вправо. " +
                "В изнаночном ряду все петли косы вяжутся изнаночными, а дополнительную спицу держат перед работой: так с лица получится тот же перекрест.",
            Phrase("коса 2×2 вправо (2 петли на доп. спицу за работой)", numberFirst = false),
            Phrase("коса 2×2 вправо (все петли изн., 2 петли на доп. спицу перед работой)", numberFirst = false),
            width = 4,
            shapes = listOf(
                line(0.2f, 0.9f, 3.8f, 0.1f),
                line(0.2f, 0.1f, 1.6f, 0.42f), line(2.4f, 0.58f, 3.8f, 0.9f),
            ),
            consumes = 4, produces = 4, termKey = "cable",
        ),
        ChartSymbol(
            "cl", Technique.KNIT, "Коса 2×2 влево",
            "Занимает 4 клетки в ряд. Первые 2 петли снимите на дополнительную спицу и оставьте перед работой, " +
                "свяжите следующие 2 лицевыми, потом 2 петли с дополнительной спицы. Верхняя линия знака идёт вверх влево. " +
                "В изнаночном ряду все петли косы вяжутся изнаночными, а дополнительную спицу держат за работой: так с лица получится тот же перекрест.",
            Phrase("коса 2×2 влево (2 петли на доп. спицу перед работой)", numberFirst = false),
            Phrase("коса 2×2 влево (все петли изн., 2 петли на доп. спицу за работой)", numberFirst = false),
            width = 4,
            shapes = listOf(
                line(0.2f, 0.1f, 3.8f, 0.9f),
                line(0.2f, 0.9f, 1.6f, 0.58f), line(2.4f, 0.42f, 3.8f, 0.1f),
            ),
            consumes = 4, produces = 4, termKey = "cable",
        ),
    )

    private fun tee(vararg slashes: Float): List<Shape> =
        listOf(line(0.25f, 0.15f, 0.75f, 0.15f), line(0.5f, 0.15f, 0.5f, 0.9f)) +
            slashes.map { y -> line(0.32f, y + 0.15f, 0.68f, y - 0.05f) }

    val crochet: List<ChartSymbol> = listOf(
        ChartSymbol(
            "ch", Technique.CROCHET, "Воздушная петля (в.п.)",
            "Маленькое колечко из нитки: протяните крючком нитку сквозь петлю на крючке.",
            Phrase("в.п."), shapes = listOf(Shape.Circle(0.5f, 0.5f, 0.2f, filled = false)), termKey = "ch",
        ),
        ChartSymbol(
            "sc", Technique.CROCHET, "Столбик без накида (сбн)",
            "Самый короткий столбик: крючок в петлю предыдущего ряда, вытянуть нитку и провязать две петли сразу.",
            Phrase("сбн"), shapes = listOf(line(0.5f, 0.2f, 0.5f, 0.8f), line(0.2f, 0.5f, 0.8f, 0.5f)), termKey = "sc",
        ),
        ChartSymbol(
            "hd", Technique.CROCHET, "Полустолбик с накидом (пссн)",
            "Сделайте накид, вденьте крючок в петлю, вытяните нитку и провяжите все три петли сразу.",
            Phrase("пссн"), shapes = tee(), termKey = "hdc",
        ),
        ChartSymbol(
            "dc", Technique.CROCHET, "Столбик с накидом (ссн)",
            "Сделайте накид, вденьте крючок в петлю, вытяните нитку и провяжите петли по две, два раза.",
            Phrase("ссн"), shapes = tee(0.5f), termKey = "dc",
        ),
        ChartSymbol(
            "tr", Technique.CROCHET, "Столбик с двумя накидами (с2н)",
            "Как столбик с накидом, но накида два: он выше. Петли провязываются по две, три раза.",
            Phrase("с2н"), shapes = tee(0.4f, 0.6f), termKey = "tr",
        ),
        ChartSymbol(
            "sl", Technique.CROCHET, "Соединительный столбик (сс)",
            "Крючок в петлю предыдущего ряда, вытянуть нитку и сразу протянуть её сквозь петлю на крючке. Почти не добавляет высоты.",
            Phrase("сс"), shapes = listOf(Shape.Circle(0.5f, 0.5f, 0.12f, filled = true)), termKey = "slst",
        ),
        ChartSymbol(
            "in", Technique.CROCHET, "Прибавка",
            "Два столбика в одну и ту же петлю предыдущего ряда: петель становится на одну больше.",
            Phrase("прибавка", "прибавки", "прибавок"),
            shapes = listOf(line(0.5f, 0.85f, 0.2f, 0.1f), line(0.5f, 0.85f, 0.8f, 0.1f)),
            consumes = 1, produces = 2, termKey = "inc",
        ),
        ChartSymbol(
            "de", Technique.CROCHET, "Убавка",
            "Два столбика, сведённых вместе в одну петлю: петель становится на одну меньше.",
            Phrase("убавка", "убавки", "убавок"),
            shapes = listOf(line(0.2f, 0.9f, 0.5f, 0.15f), line(0.8f, 0.9f, 0.5f, 0.15f)),
            consumes = 2, produces = 1, termKey = "dec",
        ),
        ChartSymbol(
            "pi", Technique.CROCHET, "Пико",
            "Маленький зубчик: цепочка из нескольких воздушных петель, закрытая в кольцо соединительным столбиком.",
            Phrase("пико"),
            shapes = listOf(Shape.Circle(0.5f, 0.35f, 0.2f, filled = false), line(0.5f, 0.55f, 0.5f, 0.9f)),
            termKey = "picot",
        ),
        noStitch,
    )

    /** Все знаки без повторов («нет петли» общий для обеих техник). */
    val all: List<ChartSymbol> = (knit + crochet).distinctBy { it.id }

    private val index: Map<String, ChartSymbol> = all.associateBy { it.id }

    operator fun get(id: String): ChartSymbol? = index[id]

    /** Знаки для палитры нужной техники (в порядке показа). */
    fun forTechnique(t: Technique): List<ChartSymbol> = when (t) {
        Technique.KNIT -> knit
        Technique.CROCHET -> crochet
    }

    /** Основной знак: им заполняется новая схема и «ластик». */
    fun default(t: Technique): ChartSymbol = when (t) {
        Technique.KNIT -> knit.first()
        Technique.CROCHET -> crochet.first { it.id == "sc" }
    }

    /** Подходит ли знак технике. «Нет петли» подходит всем. */
    fun fits(symbol: ChartSymbol, t: Technique): Boolean = symbol.technique == null || symbol.technique == t
}
