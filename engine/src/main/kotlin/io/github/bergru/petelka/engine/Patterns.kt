// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.engine

import io.github.bergru.petelka.engine.crochet.Amigurumi
import io.github.bergru.petelka.engine.crochet.CircleMotif
import io.github.bergru.petelka.engine.crochet.CrochetHat
import io.github.bergru.petelka.engine.crochet.CrochetMittens
import io.github.bergru.petelka.engine.crochet.CrochetScarf
import io.github.bergru.petelka.engine.crochet.CrochetSocks
import io.github.bergru.petelka.engine.crochet.CrochetSweater
import io.github.bergru.petelka.engine.crochet.GrannySquare
import io.github.bergru.petelka.engine.knit.Beanie
import io.github.bergru.petelka.engine.knit.Blanket
import io.github.bergru.petelka.engine.knit.CuffHat
import io.github.bergru.petelka.engine.knit.Mittens
import io.github.bergru.petelka.engine.knit.RaglanSweater
import io.github.bergru.petelka.engine.knit.ScarfSnood
import io.github.bergru.petelka.engine.knit.SetInSweater
import io.github.bergru.petelka.engine.knit.Socks
import io.github.bergru.petelka.engine.knit.YokeSweater

/** Все изделия в порядке показа на главном экране (внутри своего [Craft]). */
object Patterns {
    val all: List<Pattern> = listOf(
        CuffHat,
        Beanie,
        ScarfSnood,
        Blanket,
        Socks,
        Mittens,
        RaglanSweater,
        YokeSweater,
        SetInSweater,
        CrochetHat,
        CrochetScarf,
        CrochetMittens,
        CrochetSocks,
        CrochetSweater,
        Amigurumi,
        GrannySquare,
        CircleMotif,
    )

    fun byId(id: String): Pattern? = all.firstOrNull { it.id == id }
}
