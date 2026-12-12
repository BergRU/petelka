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

/** Изделия каталога. [ready] — калькулятор уже работает, остальные видны как план. */
enum class Catalog(val group: String, val title: String, val hint: String, val ready: Boolean = false) {
    CUFF_HAT("Спицы", "Шапка с отворотом", "Резинка, гладь, макушка клиньями", ready = true),
    BEANIE("Спицы", "Бини и другие шапки", "Двойная, «звёздочка», без отворота"),
    SCARF("Спицы", "Шарф, снуд, плед", "Размер и раппорт узора"),
    SOCKS("Спицы", "Носки", "Пятка со стенкой или «бумеранг»"),
    MITTENS("Спицы", "Варежки", "С клином большого пальца"),
    SWEATER("Спицы", "Свитер", "Реглан сверху, кокетка, втачной рукав"),
    CROCHET_HAT("Крючок", "Шапки, носки, свитеры", "Те же изделия крючком"),
    AMIGURUMI("Крючок", "Амигуруми", "Шар, цилиндр, конус по спирали"),
    MOTIFS("Крючок", "Мотивы и салфетки", "Бабушкин квадрат, круглые мотивы"),
}

@Composable
fun HomeScreen(onOpen: (Catalog) -> Unit, onGlossary: () -> Unit) {
    Scaffold(topBar = { TopBar("Петелька") }) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 24.dp + pad.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Catalog.entries.groupBy { it.group }.forEach { (group, items) ->
                item { SectionTitle(group) }
                items(items) { item -> CatalogCard(item, onOpen) }
            }
            item {
                SectionTitle("Справка")
                OutlinedButton(onClick = onGlossary, modifier = Modifier.fillMaxWidth()) {
                    Text("Словарь приёмов")
                }
            }
        }
    }
}

@Composable
private fun CatalogCard(item: Catalog, onOpen: (Catalog) -> Unit) {
    val colors = if (item.ready) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else {
        CardDefaults.cardColors()
    }
    Card(
        onClick = { onOpen(item) },
        enabled = item.ready,
        colors = colors,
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
