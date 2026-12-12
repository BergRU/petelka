// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Craft
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.Patterns

@Composable
fun HomeScreen(
    onOpen: (Pattern) -> Unit,
    onGlossary: () -> Unit,
    onProjects: () -> Unit,
    onYarn: () -> Unit,
    onChart: () -> Unit,
) {
    Scaffold(topBar = { TopBar("Петелька") }) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding(), bottom = 24.dp + pad.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onProjects, modifier = Modifier.fillMaxWidth()) { Text("Мои проекты и счётчик рядов") }
                    OutlinedButton(onClick = onYarn, modifier = Modifier.fillMaxWidth()) { Text("Расчёт пряжи") }
                    OutlinedButton(onClick = onChart, modifier = Modifier.fillMaxWidth()) { Text("Схема-сетка узора") }
                }
            }
            Craft.entries.forEach { craft ->
                val list = Patterns.all.filter { it.craft == craft }
                if (list.isNotEmpty()) {
                    item { SectionTitle(craft.title) }
                    items(list, key = { it.id }) { CatalogCard(it, onOpen) }
                }
            }
            item {
                SectionTitle("Справка")
                OutlinedButton(onClick = onGlossary, modifier = Modifier.fillMaxWidth()) { Text("Словарь приёмов") }
            }
        }
    }
}

@Composable
private fun CatalogCard(item: Pattern, onOpen: (Pattern) -> Unit) {
    Card(
        onClick = { onOpen(item) },
        enabled = item.ready,
        colors = if (item.ready) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            Text(
                if (item.ready) item.hint else "${item.hint} — скоро",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
