// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.projects

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.Patterns
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TopBar
import io.github.bergru.petelka.ui.pattern.resultItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CounterScreen(projectId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var project by remember(projectId) { mutableStateOf(ProjectStore.get(context, projectId)) }
    val p = project

    // экран не гаснет, пока открыт счётчик
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    if (p == null) {
        Scaffold(topBar = { TopBar("Счётчик рядов", onBack) }) { pad ->
            Text("Этот проект не найден. Возможно, он удалён.", Modifier.padding(pad).padding(16.dp), style = MaterialTheme.typography.bodyLarge)
        }
        return
    }

    fun change(np: Project) {
        project = np
        ProjectStore.update(context, np)
    }

    val pattern = Patterns.byId(p.patternId)
    val calc = remember(p.patternId, p.values) { pattern?.calculate(p.values) }
    val result = (calc as? Calc.Ok)?.value
    val hint = result?.tables?.firstNotNullOfOrNull { t ->
        t.rows.firstOrNull { it.row == p.row }?.let { r ->
            r.cells.mapIndexed { i, c -> t.columns.getOrNull(i)?.let { "$it: $c" } ?: c }.joinToString(", ")
        }
    }

    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { ProjectStore.addPhoto(context, p.id, uri) }
            ProjectStore.get(context, p.id)?.let { project = it }
        }
    }
    var openPhoto by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = { TopBar(p.name, onBack) }) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 32.dp,
            ),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Вы вяжете ряд", style = MaterialTheme.typography.bodyLarge)
                        Text("${p.row}", fontSize = 88.sp, style = MaterialTheme.typography.displayLarge, textAlign = TextAlign.Center)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(
                                onClick = { change(p.copy(row = (p.row - 1).coerceAtLeast(1))) },
                                modifier = Modifier.height(72.dp).weight(1f),
                            ) { Text("−1", fontSize = 24.sp) }
                            Button(
                                onClick = { change(p.copy(row = p.row + 1)) },
                                modifier = Modifier.height(72.dp).weight(2f),
                            ) { Text("+1 ряд", fontSize = 24.sp) }
                        }
                    }
                }
            }
            if (calc != null && result == null || pattern == null) {
                item {
                    Text(
                        "Это изделие больше нельзя пересчитать: описание в приложении изменилось. Счётчик работает, но подсказок по рядам не будет.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
            if (hint != null) {
                item {
                    Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Text("В этом ряду: $hint", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Повторы узора", style = MaterialTheme.typography.titleMedium)
                        Text("Считайте, сколько раз вы повторили раппорт (узор, который повторяется).", style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            OutlinedButton(onClick = { change(p.copy(repeats = (p.repeats - 1).coerceAtLeast(0))) }, modifier = Modifier.height(56.dp)) { Text("−1", fontSize = 20.sp) }
                            Text("${p.repeats}", fontSize = 40.sp)
                            Button(onClick = { change(p.copy(repeats = p.repeats + 1)) }, modifier = Modifier.height(56.dp)) { Text("+1", fontSize = 20.sp) }
                        }
                        if (p.repeats > 0) TextButton(onClick = { change(p.copy(repeats = 0)) }) { Text("Начать повторы заново") }
                    }
                }
            }
            item {
                SectionTitle("Заметки")
                OutlinedTextField(
                    value = p.notes,
                    onValueChange = { change(p.copy(notes = it.take(5000))) },
                    placeholder = { Text("Например: «спицы 4 мм, моток из второй партии»") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
            }
            item {
                SectionTitle("Фото")
                if (p.photos.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        items(p.photos) { name ->
                            Thumb(name, 96) { openPhoto = name }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Добавить фото") }
            }
            if (result != null) {
                item { Spacer(Modifier.height(8.dp)) }
                resultItems(result, p.row)
            }
        }
    }

    openPhoto?.let { name ->
        AlertDialog(
            onDismissRequest = { openPhoto = null },
            confirmButton = { TextButton(onClick = { openPhoto = null }) { Text("Закрыть") } },
            dismissButton = {
                TextButton(onClick = {
                    ProjectStore.removePhoto(context, p.id, name)
                    ProjectStore.get(context, p.id)?.let { project = it }
                    openPhoto = null
                }) { Text("Удалить фото") }
            },
            text = { Thumb(name, 900, Modifier.fillMaxWidth(), fit = true) {} },
        )
    }
}

@Composable
private fun Thumb(name: String, size: Int, modifier: Modifier = Modifier, fit: Boolean = false, onClick: () -> Unit) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, name, size) {
        value = withContext(Dispatchers.IO) { ProjectStore.thumbnail(context, name, size) }
    }
    val m = if (fit) modifier else modifier.size(96.dp)
    Box(m.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        bmp?.let {
            Image(
                it.asImageBitmap(), contentDescription = "Фото проекта",
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                modifier = if (fit) Modifier.fillMaxWidth() else Modifier.size(96.dp),
            )
        } ?: Text("…")
    }
}
