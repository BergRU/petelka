// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.projects

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.Patterns
import io.github.bergru.petelka.ui.TopBar

/** Сохранение расчёта в проекты. */
object ProjectActions {
    /** Проект, сохранённый последним в этой работе приложения: повторное нажатие не плодит копии. */
    private var lastSavedId: String? = null

    fun save(context: Context, pattern: Pattern, values: Map<String, String>) {
        val app = context.applicationContext
        val last = lastSavedId?.let { ProjectStore.get(app, it) }
        if (last != null && last.patternId == pattern.id && last.values == values) {
            Toast.makeText(app, "Этот расчёт уже в моих проектах", Toast.LENGTH_SHORT).show()
            return
        }
        ProjectStore.create(app, pattern.id, ProjectStore.defaultName(pattern.id), values) { p ->
            if (p != null) {
                lastSavedId = p.id
                Toast.makeText(app, "Сохранено в мои проекты", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(app, ProjectStore.SAVE_FAILED, Toast.LENGTH_LONG).show()
            }
        }
    }
}

@Composable
fun ProjectsScreen(onBack: () -> Unit, onOpenProject: (projectId: String) -> Unit) {
    val context = LocalContext.current
    var projects by remember { mutableStateOf(ProjectStore.list(context)) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    Scaffold(topBar = { TopBar("Мои проекты", onBack) }) { pad ->
        if (projects.isEmpty()) {
            Text(
                "Пока пусто. Посчитайте изделие и нажмите «Сохранить в мои проекты».",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(pad).padding(16.dp),
            )
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(projects, key = { it.id }) { p ->
                Card(Modifier.fillMaxWidth().clickable { onOpenProject(p.id) }) {
                    Column(Modifier.padding(16.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            Patterns.byId(p.patternId)?.title ?: "Изделие недоступно",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text("Сейчас ряд ${p.row}", style = MaterialTheme.typography.bodyLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { renaming = p }) { Text("Переименовать") }
                            TextButton(onClick = { deleting = p }) { Text("Удалить") }
                        }
                    }
                }
            }
        }
    }

    renaming?.let { p ->
        var text by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Название проекта") },
            text = { OutlinedTextField(text, { text = it.take(80) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) {
                        ProjectStore.update(context, p.id) { it.copy(name = text.trim()) }
                        projects = ProjectStore.list(context)
                    }
                    renaming = null
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Отмена") } },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить проект?") },
            text = { Text("«${p.name}» будет удалён вместе с заметками и фото. Вернуть его нельзя.") },
            confirmButton = {
                TextButton(onClick = {
                    ProjectStore.delete(context, p.id)
                    projects = ProjectStore.list(context)
                    deleting = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Оставить") } },
        )
    }
}
