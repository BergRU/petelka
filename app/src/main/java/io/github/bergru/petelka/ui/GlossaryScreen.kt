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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Glossary

@Composable
fun GlossaryScreen(onBack: () -> Unit) {
    Scaffold(topBar = { TopBar("Словарь приёмов", onBack) }) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 8.dp, bottom = 24.dp + pad.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Glossary.terms.sortedBy { it.title }) { term ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(term.title, style = MaterialTheme.typography.titleMedium)
                        Text(term.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
