// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.pattern

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.PatternResult
import io.github.bergru.petelka.engine.RowTable
import io.github.bergru.petelka.engine.Step
import io.github.bergru.petelka.engine.TableRow
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TermChips
import io.github.bergru.petelka.ui.TopBar

@Composable
fun PatternResultScreen(
    pattern: Pattern,
    values: Map<String, String>,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onYarn: (areaCm2: Double) -> Unit,
) {
    val result = remember(pattern.id, values) { (pattern.calculate(values) as? Calc.Ok)?.value }
    Scaffold(topBar = { TopBar(pattern.title, onBack) }) { pad ->
        if (result == null) {
            Text("Данные изменились — вернитесь к форме.", Modifier.padding(pad).padding(16.dp))
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding(), bottom = 32.dp + pad.calculateBottomPadding(),
            ),
        ) {
            resultItems(result)
            item {
                Spacer(Modifier.height(24.dp))
                Button(onClick = onSave, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text("Сохранить в мои проекты")
                }
                result.fabricAreaCm2?.let { area ->
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { onYarn(area) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Сколько нужно пряжи")
                    }
                }
            }
        }
    }
}

/**
 * Содержимое результата: итог, выкройки, шаги, таблицы. Вынесено отдельно, чтобы счётчик рядов
 * в проекте показывал то же самое. [currentRow] — подсветить строку таблицы с этим рядом.
 */
fun androidx.compose.foundation.lazy.LazyListScope.resultItems(result: PatternResult, currentRow: Int? = null) {
    item {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(result.headline, style = MaterialTheme.typography.headlineSmall)
                if (result.summary.isNotBlank()) Text(result.summary, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    if (result.notes.isNotEmpty()) {
        item {
            Column(Modifier.padding(top = 12.dp)) {
                result.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary) }
            }
        }
    }
    items(result.schematics) { s ->
        SectionTitle(s.title)
        SchematicView(s)
    }
    item { SectionTitle("Как вязать") }
    items(result.steps) { StepBlock(it) }
    result.tables.forEach { table -> tableItems(table, currentRow) }
}

@Composable
fun StepBlock(step: Step) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(step.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(step.text, style = MaterialTheme.typography.bodyLarge)
        if (step.terms.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            TermChips(step.terms)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tableItems(table: RowTable, currentRow: Int?) {
    val weights = table.columns.mapIndexed { i, c -> if (i == table.columns.lastIndex && c.length > 8) 1.6f else 1f }
    item {
        SectionTitle(table.title)
        table.note?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(vertical = 8.dp),
        ) { table.columns.forEachIndexed { i, c -> Cell(c, weights[i], bold = true) } }
    }
    items(table.rows) { r -> TableLine(r, weights, current = r.row != null && r.row == currentRow) }
}

@Composable
private fun TableLine(r: TableRow, weights: List<Float>, current: Boolean) {
    val bg = when {
        current -> MaterialTheme.colorScheme.primaryContainer
        r.highlight -> MaterialTheme.colorScheme.surfaceVariant
        else -> null
    }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (bg != null) Modifier.background(bg) else Modifier)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Start,
        ) { r.cells.forEachIndexed { i, c -> Cell(c, weights.getOrElse(i) { 1f }, bold = r.highlight || current) } }
        HorizontalDivider()
    }
}

@Composable
private fun RowScope.Cell(text: String, weight: Float, bold: Boolean = false) {
    Text(
        text,
        modifier = Modifier.weight(weight).padding(horizontal = 2.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    )
}
