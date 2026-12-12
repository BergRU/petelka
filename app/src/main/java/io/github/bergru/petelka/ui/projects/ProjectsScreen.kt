// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.projects

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.ui.TopBar

/** ЗАГОТОВКА: сохранение расчёта в проекты. */
object ProjectActions {
    fun save(context: Context, pattern: Pattern, values: Map<String, String>) {
        Toast.makeText(context, "Проекты появятся в следующей версии", Toast.LENGTH_SHORT).show()
    }
}

/** ЗАГОТОВКА: список проектов. */
@Composable
fun ProjectsScreen(onBack: () -> Unit, onOpenProject: (projectId: String) -> Unit) {
    Scaffold(topBar = { TopBar("Мои проекты", onBack) }) { pad ->
        Text("Скоро здесь будут ваши проекты.", Modifier.padding(pad).padding(16.dp))
    }
}

/** ЗАГОТОВКА: счётчик рядов проекта. */
@Composable
fun CounterScreen(projectId: String, onBack: () -> Unit) {
    Scaffold(topBar = { TopBar("Счётчик рядов", onBack) }) { pad ->
        Text("Скоро.", Modifier.padding(pad).padding(16.dp))
    }
}
