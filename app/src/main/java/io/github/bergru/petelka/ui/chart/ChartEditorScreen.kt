// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.ui.TopBar

/** ЗАГОТОВКА: редактор схем-сеток. */
@Composable
fun ChartEditorScreen(onBack: () -> Unit) {
    Scaffold(topBar = { TopBar("Схема-сетка", onBack) }) { pad ->
        Text("Скоро.", Modifier.padding(pad).padding(16.dp))
    }
}
