// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.bergru.petelka.ui.hat.CuffHatForm
import io.github.bergru.petelka.ui.hat.CuffHatResult
import io.github.bergru.petelka.ui.hat.rememberCuffHatFormState

/** Экраны приложения. Хранятся строкой, чтобы переживать поворот экрана. */
private object Screen {
    const val HOME = "home"
    const val CUFF_HAT = "cuff_hat"
    const val CUFF_HAT_RESULT = "cuff_hat_result"
    const val GLOSSARY = "glossary"
}

@Composable
fun PetelkaApp() {
    // Стопка экранов одной строкой «home/cuff_hat/…» — так она сохраняется при повороте без своих Saver.
    var path by rememberSaveable { mutableStateOf(Screen.HOME) }
    val stack = path.split('/')
    val hatForm = rememberCuffHatFormState()

    fun open(screen: String) { path = "$path/$screen" }
    fun back() { if (stack.size > 1) path = stack.dropLast(1).joinToString("/") }

    BackHandler(enabled = stack.size > 1) { back() }

    when (stack.last()) {
        Screen.CUFF_HAT -> CuffHatForm(
            state = hatForm,
            onBack = ::back,
            onCalculated = { open(Screen.CUFF_HAT_RESULT) },
        )
        Screen.CUFF_HAT_RESULT -> CuffHatResult(state = hatForm, onBack = ::back)
        Screen.GLOSSARY -> GlossaryScreen(onBack = ::back)
        else -> HomeScreen(
            onOpen = { item ->
                when (item) {
                    Catalog.CUFF_HAT -> open(Screen.CUFF_HAT)
                    else -> Unit
                }
            },
            onGlossary = { open(Screen.GLOSSARY) },
        )
    }
}
