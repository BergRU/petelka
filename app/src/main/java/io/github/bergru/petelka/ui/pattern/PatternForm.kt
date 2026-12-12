// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.pattern

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.ChoiceInput
import io.github.bergru.petelka.engine.GENERAL_ERROR
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.Pattern
import io.github.bergru.petelka.engine.isVisible
import io.github.bergru.petelka.ui.NumberField
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TermChips
import io.github.bergru.petelka.ui.TopBar

/**
 * Форма любого изделия, собранная по [Pattern.inputs]. Значения — строки как есть,
 * проверка и тексты ошибок приходят из движка.
 */
@Composable
fun PatternForm(
    pattern: Pattern,
    values: Map<String, String>,
    onValues: (Map<String, String>) -> Unit,
    onBack: () -> Unit,
    onCalculated: () -> Unit,
) {
    var errors by remember(pattern.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    fun set(id: String, v: String) = onValues(values + (id to v))

    Scaffold(topBar = { TopBar(pattern.title, onBack) }) { pad ->
        Column(
            Modifier
                .padding(pad)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            if (pattern.intro.isNotBlank()) {
                Text(pattern.intro, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
            if (pattern.example.isNotEmpty()) {
                TextButton(onClick = { onValues(pattern.defaults() + pattern.example); errors = emptyMap() }) {
                    Text("Заполнить примером")
                }
            }

            var section: String? = null
            pattern.inputs.filter { it.isVisible(values, pattern.inputs) }.forEach { spec ->
                if (spec.section != section) {
                    section = spec.section
                    SectionTitle(spec.section)
                    if (pattern.presets.isNotEmpty() && spec.section == firstSectionAfterGauge(pattern)) {
                        PresetPicker(pattern) { onValues(values + it); errors = errors - it.keys }
                    }
                }
                when (spec) {
                    is NumberInput -> {
                        NumberField(spec.label, values[spec.id].orEmpty(), { set(spec.id, it) }, spec.unit, errors[spec.id])
                        spec.hint?.let { Hint(it) }
                    }
                    is ChoiceInput -> {
                        Text(spec.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        Choice(spec, values[spec.id] ?: spec.default) { set(spec.id, it) }
                        spec.hint?.let { Hint(it) }
                    }
                }
                if (spec.terms.isNotEmpty()) TermChips(spec.terms)
            }

            Spacer(Modifier.height(24.dp))
            errors[GENERAL_ERROR]?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (errors.keys.any { it != GENERAL_ERROR }) {
                Text(
                    "Проверьте поля, отмеченные красным.",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Button(
                onClick = {
                    when (val r = pattern.calculate(values)) {
                        is Calc.Ok -> { errors = emptyMap(); onCalculated() }
                        is Calc.Invalid -> errors = r.errors
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Рассчитать") }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Пресеты показываем в первой группе после плотности (обычно это «Размер»). */
private fun firstSectionAfterGauge(p: Pattern): String =
    p.inputs.map { it.section }.distinct().firstOrNull { it != io.github.bergru.petelka.engine.Inputs.GAUGE_SECTION }
        ?: p.inputs.first().section

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

@Composable
private fun PresetPicker(pattern: Pattern, onPick: (Map<String, String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var picked by remember(pattern.id) { mutableStateOf<String?>(null) }
    Box(Modifier.padding(bottom = 4.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(picked ?: pattern.presetsLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            pattern.presets.forEach { preset ->
                DropdownMenuItem(
                    text = { Text(preset.title) },
                    onClick = { onPick(preset.values); picked = preset.title; open = false },
                )
            }
        }
    }
}

@Composable
private fun Choice(spec: ChoiceInput, selected: String, onSelect: (String) -> Unit) {
    // Больше трёх длинных вариантов в ряд не помещаются — тогда выпадающий список.
    val compact = spec.options.size <= 3 || spec.options.all { it.title.length <= 4 }
    if (compact) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            spec.options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option.id == selected,
                    onClick = { onSelect(option.id) },
                    shape = SegmentedButtonDefaults.itemShape(index, spec.options.size),
                ) { Text(option.title, maxLines = 2) }
            }
        }
    } else {
        var open by remember { mutableStateOf(false) }
        Box(Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(spec.options.firstOrNull { it.id == selected }?.title ?: "Выбрать")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                spec.options.forEach { option ->
                    DropdownMenuItem(text = { Text(option.title) }, onClick = { onSelect(option.id); open = false })
                }
            }
        }
    }
}
