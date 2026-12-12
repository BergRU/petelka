// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine.knit

import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.GENERAL_ERROR
import io.github.bergru.petelka.engine.InputSpec
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.PatternResult
import io.github.bergru.petelka.engine.Term
import io.github.bergru.petelka.engine.Values
import io.github.bergru.petelka.engine.invalid

/** ЗАГОТОВКА: изделие ещё не сделано ([ready] = false). */
object SetInSweater : Pattern {
    override val id = "knit_set_in"
    override val craft = Craft.KNIT
    override val title = "Свитер со втачным рукавом"
    override val hint = "Детали по выкройке, шов «матрац»"
    override val ready = false
    override val inputs: List<InputSpec> = emptyList()
    override fun compute(v: Values): Calc<PatternResult> = invalid(GENERAL_ERROR, "Это изделие ещё в работе.")
}

/** Термины, нужные только этому изделию. Общие — в Glossary.kt (BASIC/KNIT/CROCHET_TERMS). */
internal val SET_IN_TERMS: List<Term> = emptyList()
