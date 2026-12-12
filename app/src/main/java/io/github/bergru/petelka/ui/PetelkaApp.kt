// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.bergru.petelka.engine.Patterns
import io.github.bergru.petelka.ui.chart.ChartEditorScreen
import io.github.bergru.petelka.ui.pattern.PatternForm
import io.github.bergru.petelka.ui.pattern.PatternResultScreen
import io.github.bergru.petelka.ui.projects.CounterScreen
import io.github.bergru.petelka.ui.projects.ProjectActions
import io.github.bergru.petelka.ui.projects.ProjectsScreen
import io.github.bergru.petelka.ui.yarn.YarnScreen
import org.json.JSONObject

/**
 * Экраны — строки вида «form:knit_socks», «counter:<id проекта>», «yarn:1234.5».
 * Стопка экранов хранится одной строкой через «/», поэтому переживает поворот экрана.
 */
private object Screen {
    const val HOME = "home"
    const val FORM = "form:"
    const val RESULT = "result:"
    const val GLOSSARY = "glossary"
    const val PROJECTS = "projects"
    const val COUNTER = "counter:"
    const val YARN = "yarn:"
    const val CHART = "chart"
}

/** Введённые значения всех форм: id изделия → поля. Сохраняются при повороте экрана. */
private val formsSaver = Saver<Map<String, Map<String, String>>, String>(
    save = { forms -> JSONObject(forms.mapValues { JSONObject(it.value) }).toString() },
    restore = { text ->
        val o = JSONObject(text)
        o.keys().asSequence().associateWith { k ->
            val inner = o.getJSONObject(k)
            inner.keys().asSequence().associateWith { inner.getString(it) }
        }
    },
)

@Composable
fun PetelkaApp() {
    var path by rememberSaveable { mutableStateOf(Screen.HOME) }
    var forms by rememberSaveable(stateSaver = formsSaver) { mutableStateOf(emptyMap<String, Map<String, String>>()) }
    val context = LocalContext.current
    val stack = path.split('/')
    val screen = stack.last()

    fun open(s: String) { path = "$path/$s" }
    fun back() { if (stack.size > 1) path = stack.dropLast(1).joinToString("/") }
    fun valuesOf(id: String): Map<String, String> =
        forms[id] ?: Patterns.byId(id)?.defaults().orEmpty()

    BackHandler(enabled = stack.size > 1) { back() }

    when {
        screen.startsWith(Screen.FORM) -> {
            val pattern = Patterns.byId(screen.removePrefix(Screen.FORM)) ?: return back()
            PatternForm(
                pattern = pattern,
                values = valuesOf(pattern.id),
                onValues = { forms = forms + (pattern.id to it) },
                onBack = ::back,
                onCalculated = { open(Screen.RESULT + pattern.id) },
            )
        }
        screen.startsWith(Screen.RESULT) -> {
            val pattern = Patterns.byId(screen.removePrefix(Screen.RESULT)) ?: return back()
            val values = valuesOf(pattern.id)
            PatternResultScreen(
                pattern = pattern,
                values = values,
                onBack = ::back,
                onSave = { ProjectActions.save(context, pattern, values) },
                onYarn = { area -> open(Screen.YARN + area) },
            )
        }
        screen == Screen.GLOSSARY -> GlossaryScreen(onBack = ::back)
        screen == Screen.PROJECTS -> ProjectsScreen(
            onBack = ::back,
            onOpenProject = { id -> open(Screen.COUNTER + id) },
        )
        screen.startsWith(Screen.COUNTER) -> CounterScreen(projectId = screen.removePrefix(Screen.COUNTER), onBack = ::back)
        screen.startsWith(Screen.YARN) -> YarnScreen(
            initialAreaCm2 = screen.removePrefix(Screen.YARN).toDoubleOrNull(),
            onBack = ::back,
        )
        screen == Screen.CHART -> ChartEditorScreen(onBack = ::back)
        else -> HomeScreen(
            onOpen = { pattern -> open(Screen.FORM + pattern.id) },
            onGlossary = { open(Screen.GLOSSARY) },
            onProjects = { open(Screen.PROJECTS) },
            onYarn = { open(Screen.YARN) },
            onChart = { open(Screen.CHART) },
        )
    }
}
