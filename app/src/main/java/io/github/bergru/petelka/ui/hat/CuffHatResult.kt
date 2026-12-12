// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.hat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.hat.CrownRow
import io.github.bergru.petelka.engine.rowsWord
import io.github.bergru.petelka.engine.stitchesWord
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TermChips
import io.github.bergru.petelka.ui.TopBar

@Composable
fun CuffHatResult(state: CuffHatFormState, onBack: () -> Unit) {
    val input = state.input()
    val plan = remember(input) { (state.calculate() as? Calc.Ok)?.value }
    Scaffold(topBar = { TopBar("Шапка с отворотом", onBack) }) { pad ->
        if (plan == null) {
            Text("Данные изменились — вернитесь к форме.", Modifier.padding(pad).padding(16.dp))
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 32.dp + pad.calculateBottomPadding()),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Наберите ${stitchesWord(plan.castOn)}", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "и провяжите ${rowsWord(plan.totalRows)}: отворот ${plan.cuffRows}, гладь ${plan.bodyRows}, " +
                                "макушка ${plan.crownRows}.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
            item {
                SectionTitle("Выкройка")
                HatShape(plan)
            }
            item { SectionTitle("Как вязать") }
            items(plan.steps) { step ->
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
            item {
                SectionTitle("Макушка по рядам")
                Text(
                    "Строки с убавками выделены. Ряды без убавок вяжутся лицевыми.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                CrownHeader()
            }
            items(plan.crown, key = { it.row }) { CrownLine(it) }
        }
    }
}

@Composable
private fun CrownHeader() {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(vertical = 8.dp),
    ) {
        Cell("Ряд", 0.8f, bold = true)
        Cell("Убавить", 1f, bold = true)
        Cell("Петель", 1f, bold = true)
        Cell("На 4 спицах", 1.6f, bold = true)
    }
}

@Composable
private fun CrownLine(r: CrownRow) {
    val dec = r.decreases > 0
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (dec) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Start,
        ) {
            Cell("${r.row}", 0.8f, bold = dec)
            Cell(if (dec) "−${r.decreases}" else "—", 1f, bold = dec)
            Cell("${r.stitchesLeft}", 1f, bold = dec)
            Cell(r.perNeedle.joinToString(" · "), 1.6f)
        }
        HorizontalDivider()
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(text: String, weight: Float, bold: Boolean = false) {
    Text(
        text,
        modifier = Modifier.weight(weight),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    )
}
