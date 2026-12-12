// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.chart.Chart
import io.github.bergru.petelka.engine.chart.Mode
import io.github.bergru.petelka.engine.chart.Technique
import io.github.bergru.petelka.engine.parseNumber
import io.github.bergru.petelka.ui.NumberField
import io.github.bergru.petelka.ui.TopBar

/** Схема-сетка узора: список своих схем и редактор. Схемы хранятся в файле внутри приложения. */
@Composable
fun ChartEditorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val loaded = remember { ChartStore.load(context) }
    var charts by remember { mutableStateOf(loaded.charts) }
    val canSave = loaded.canSave
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    fun persist(list: List<SavedChart>) {
        charts = list
        if (!canSave) {
            Toast.makeText(context, "Файл со схемами не удалось прочитать, поэтому изменения не сохраняются, чтобы ничего не потерять. Перезапустите приложение.", Toast.LENGTH_LONG).show()
        } else if (!ChartStore.save(context, list)) {
            Toast.makeText(context, "Не получилось сохранить схемы: проверьте свободное место", Toast.LENGTH_LONG).show()
        }
    }

    val open = charts.firstOrNull { it.id == openId }
    BackHandler(enabled = open != null) { openId = null }

    if (open != null) {
        ChartEditor(
            initial = open,
            onSave = { s -> persist(charts.map { if (it.id == s.id) s else it }) },
            onClose = { openId = null },
        )
        return
    }

    Scaffold(topBar = { TopBar("Схема-сетка", onBack) }) { pad ->
        LazyColumn(
            Modifier.padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "Рисуйте узор по клеткам: одна клетка — одна петля. Приложение само напишет узор словами по рядам.",
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp),
                )
                Button(onClick = { creating = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Новая схема") }
                if (charts.isEmpty()) {
                    Text("Пока схем нет. Нажмите «Новая схема».", modifier = Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(charts, key = { it.id }) { s ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth().clickable { openId = s.id },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${s.chart.width}×${s.chart.height}, ${s.chart.technique.title.lowercase()}, ${s.chart.mode.title.lowercase()}" +
                                if (s.row > 0) ". Вы на ряду ${s.row}" else "",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row {
                            TextButton(onClick = { openId = s.id }) { Text("Открыть") }
                            TextButton(onClick = { renaming = s.id }) { Text("Переименовать") }
                            TextButton(onClick = { deleting = s.id }) { Text("Удалить") }
                        }
                    }
                }
            }
            item { Text("", Modifier.padding(bottom = 24.dp)) }
        }
    }

    if (creating) {
        NewChartDialog(onDismiss = { creating = false }) { name, chart ->
            val s = SavedChart(SavedChart.newId(), name, chart)
            persist(charts + s)
            creating = false
            openId = s.id
        }
    }
    renaming?.let { id ->
        val s = charts.firstOrNull { it.id == id }
        if (s == null) renaming = null else NameDialog(s.name, onDismiss = { renaming = null }) { name ->
            persist(charts.map { if (it.id == id) it.copy(name = name) else it })
            renaming = null
        }
    }
    deleting?.let { id ->
        val s = charts.firstOrNull { it.id == id }
        if (s == null) deleting = null else AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить схему?") },
            text = { Text("Схема «${s.name}» будет удалена насовсем, вернуть её не получится.") },
            confirmButton = { TextButton(onClick = { persist(charts.filter { it.id != id }); deleting = null }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Оставить") } },
        )
    }
}

@Composable
private fun NameDialog(initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Название схемы") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(ChartStore.MAX_NAME) },
                singleLine = true, label = { Text("Название") }, modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onOk(ChartStore.cleanName(name)) }) { Text("Готово") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun NewChartDialog(onDismiss: () -> Unit, onOk: (String, Chart) -> Unit) {
    var name by remember { mutableStateOf("") }
    var technique by remember { mutableStateOf(Technique.KNIT) }
    var mode by remember { mutableStateOf(Mode.FLAT) }
    var w by remember { mutableStateOf("10") }
    var h by remember { mutableStateOf("10") }
    val wi = parseNumber(w)?.toInt()
    val hi = parseNumber(h)?.toInt()
    val wErr = if (wi == null || wi !in 1..Chart.MAX_WIDTH) "От 1 до ${Chart.MAX_WIDTH} клеток" else null
    val hErr = if (hi == null || hi !in 1..Chart.MAX_HEIGHT) "От 1 до ${Chart.MAX_HEIGHT} рядов" else null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новая схема") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(ChartStore.MAX_NAME) },
                    singleLine = true, label = { Text("Название (можно позже)") }, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Technique.entries.forEach { t -> FilterChip(technique == t, { technique = t }, { Text(t.title) }) }
                }
                Mode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.title) }) }
                NumberField("Ширина (петель)", w, { w = it.filter { c -> c.isDigit() } }, "", wErr)
                NumberField("Высота (рядов)", h, { h = it.filter { c -> c.isDigit() } }, "", hErr)
            }
        },
        confirmButton = {
            TextButton(
                enabled = wErr == null && hErr == null,
                onClick = { onOk(ChartStore.cleanName(name.ifBlank { "Новая схема" }), Chart.blank(technique, mode, wi!!, hi!!)) },
            ) { Text("Создать") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
