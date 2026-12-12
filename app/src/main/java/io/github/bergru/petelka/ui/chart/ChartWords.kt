// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.chart.ChartSymbols
import io.github.bergru.petelka.engine.chart.ChartText
import io.github.bergru.petelka.engine.chart.Mode
import io.github.bergru.petelka.engine.chart.Technique
import io.github.bergru.petelka.engine.parseNumber
import io.github.bergru.petelka.ui.NumberField
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TermChips

/** Схема словами: ряд за рядом, с отметкой текущего ряда и знаками, которые встретились. */
@Composable
fun ChartWords(saved: SavedChart, onChange: (SavedChart) -> Unit, modifier: Modifier = Modifier) {
    val chart = saved.chart
    var widthText by remember(saved.id) { mutableStateOf(if (saved.fabricWidth > 0) saved.fabricWidth.toString() else "") }
    val fabric = parseNumber(widthText)?.toInt()?.takeIf { it in 1..10_000 }
    val description = remember(chart, fabric) { ChartText.describe(chart, fabric) }
    val used = remember(chart) {
        val ids = chart.cells.map { it.symbol }.toSet()
        ChartSymbols.forTechnique(chart.technique).filter { it.id in ids }
    }
    val terms = buildList {
        add("chart_symbol"); add("chart_repeat")
        if (chart.mode == Mode.FLAT && chart.technique == Technique.KNIT) add("chart_wrong_side")
        if (chart.isJacquard) { add("jacquard"); add("floats") }
        if (used.any { it.width > 1 }) add("cable")
        if (used.any { it.id == ChartSymbols.NOSTITCH }) add("no_stitch")
    }

    LazyColumn(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(description.intro, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
            NumberField(
                label = "Сколько петель в ряду изделия (необязательно)",
                value = widthText,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(4)
                    widthText = digits
                    onChange(saved.copy(fabricWidth = digits.toIntOrNull() ?: 0))
                },
                suffix = "петель",
                error = null,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                "Если вписать, схема будет описана с повтором: «Повторить 5 раз: …». Ширина схемы — ${chart.width} клеток.",
                style = MaterialTheme.typography.bodySmall,
            )
            description.notes.forEach {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            SectionTitle("Ряды")
        }
        items(description.rows, key = { it.row }) { row ->
            val current = row.row == saved.row
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                ),
                border = if (current) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(row.title, fontWeight = FontWeight.Bold)
                    Text(row.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 4.dp))
                    OutlinedButton(onClick = { onChange(saved.copy(row = if (current) 0 else row.row)) }) {
                        Text(if (current) "Снять отметку" else "Я на этом ряду")
                    }
                }
            }
        }
        item {
            SectionTitle("Знаки в этой схеме")
            used.forEach { s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SymbolPicture(s, Color(chart.palette[0]), inkFor(chart.palette[0]), cell = 32.dp)
                    Column {
                        Text(s.title, fontWeight = FontWeight.Bold)
                        Text(s.explain, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            SectionTitle("Что это значит")
            TermChips(terms)
            Text("", modifier = Modifier.padding(bottom = 24.dp))
        }
    }
}
