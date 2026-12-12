// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.yarn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.NumberInput
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.plural
import io.github.bergru.petelka.engine.yarn.Yarn
import io.github.bergru.petelka.ui.NumberField
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TermChips
import io.github.bergru.petelka.ui.TopBar
import kotlin.math.roundToInt

/** Значения полей формы: карта «id → текст», переживает поворот экрана. */
private val FormSaver = Saver<Map<String, String>, List<String>>(
    save = { m -> m.flatMap { listOf(it.key, it.value) } },
    restore = { l -> l.chunked(2).associate { it[0] to it[1] } },
)

/** Число для людей: до одного знака после запятой, «,0» не пишем. */
private fun num(x: Double): String = fmtCm(x)

private fun gramsText(x: Double): String = "${num(x)} г"

/** Расчёт пряжи. [initialAreaCm2] — площадь полотна из расчёта изделия, если пришли оттуда. */
@Composable
fun YarnScreen(initialAreaCm2: Double?, onBack: () -> Unit) {
    val prefilled = initialAreaCm2?.takeIf { it >= 1.0 }?.roundToInt()?.toString()
    var usage by rememberSaveable(stateSaver = FormSaver) {
        mutableStateOf(if (prefilled != null) mapOf(Yarn.AREA to prefilled) else emptyMap())
    }
    var replace by rememberSaveable(stateSaver = FormSaver) { mutableStateOf(emptyMap<String, String>()) }
    var byArea by rememberSaveable { mutableStateOf(prefilled != null) }
    var byGrams by rememberSaveable { mutableStateOf(true) }
    var usageShown by rememberSaveable { mutableStateOf(false) }
    var replaceShown by rememberSaveable { mutableStateOf(false) }

    // В режиме «ширина × длина» поле площади не участвует в расчёте.
    val usageRaw = if (byArea) usage - Yarn.AREA_W - Yarn.AREA_H else usage - Yarn.AREA
    val replaceRaw = if (byGrams) replace - Yarn.NEED_SKEINS - Yarn.ORIG_SKEIN_G else replace - Yarn.NEED_G
    val usageCalc = Yarn.usage(usageRaw)
    val replaceCalc = Yarn.replace(replaceRaw)
    val usageErrors = if (usageShown) (usageCalc as? Calc.Invalid)?.errors.orEmpty() else emptyMap()
    val replaceErrors = if (replaceShown) (replaceCalc as? Calc.Invalid)?.errors.orEmpty() else emptyMap()

    @Composable
    fun UField(spec: NumberInput) {
        NumberField(spec.label, usage[spec.id].orEmpty(), { usage = usage + (spec.id to it) }, spec.unit, usageErrors[spec.id])
        Hint(spec, usageErrors[spec.id])
    }

    @Composable
    fun RField(spec: NumberInput) {
        NumberField(spec.label, replace[spec.id].orEmpty(), { replace = replace + (spec.id to it) }, spec.unit, replaceErrors[spec.id])
        Hint(spec, replaceErrors[spec.id])
    }

    Scaffold(topBar = { TopBar("Расчёт пряжи", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ─────────── Сколько нужно пряжи ───────────
            SectionTitle("Сколько нужно пряжи")
            Text(
                "Свяжите образец той же пряжей и тем же узором, что и изделие, взвесьте его и измерьте. " +
                    "Без образца точно посчитать нельзя: расход зависит от плотности вязания.",
                style = MaterialTheme.typography.bodyMedium,
            )
            TermChips(listOf("yarn_sample", "yarn_reserve", "yarn_skein_weight", "yarn_meterage"))

            Text("Ваш образец", style = MaterialTheme.typography.titleSmall)
            UField(Yarn.sampleGrams)
            UField(Yarn.sampleWidth)
            UField(Yarn.sampleHeight)

            Text("Изделие", style = MaterialTheme.typography.titleSmall)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !byArea, onClick = { byArea = false }, label = { Text("Ширина и длина") })
                FilterChip(selected = byArea, onClick = { byArea = true }, label = { Text("Площадь") })
            }
            if (byArea) {
                UField(Yarn.areaTotal)
                if (prefilled != null && usage[Yarn.AREA] == prefilled) {
                    Text("Площадь взята из расчёта изделия. Её можно поправить.", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                UField(Yarn.areaWidth)
                UField(Yarn.areaHeight)
                Text(
                    "Для шапки, свитера и других сложных форм проще взять площадь из расчёта изделия.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            UField(Yarn.reservePercent)

            Text("Пряжа", style = MaterialTheme.typography.titleSmall)
            UField(Yarn.skeinGrams)
            UField(Yarn.skeinMeters)

            Button(onClick = { usageShown = true }, Modifier.fillMaxWidth()) { Text("Посчитать пряжу") }
            if (usageErrors.isNotEmpty()) ErrorNote()
            if (usageShown) (usageCalc as? Calc.Ok)?.value?.let { UsageResult(it) }

            // ─────────── Замена пряжи ───────────
            SectionTitle("Замена пряжи")
            Text(
                "В описании названа одна пряжа, а у вас другая? Сравним метраж и пересчитаем, сколько взять.",
                style = MaterialTheme.typography.bodyMedium,
            )
            RField(Yarn.origMeterage)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = byGrams, onClick = { byGrams = true }, label = { Text("Нужно граммов") })
                FilterChip(selected = !byGrams, onClick = { byGrams = false }, label = { Text("Нужно мотков") })
            }
            if (byGrams) {
                RField(Yarn.needGrams)
            } else {
                RField(Yarn.needSkeins)
                RField(Yarn.origSkeinGrams)
            }
            RField(Yarn.newMeterage)
            RField(Yarn.newSkeinGrams)
            OutlinedButton(onClick = { replaceShown = true }, Modifier.fillMaxWidth()) { Text("Пересчитать на новую пряжу") }
            if (replaceErrors.isNotEmpty()) ErrorNote()
            if (replaceShown) (replaceCalc as? Calc.Ok)?.value?.let { ReplaceResult(it) }
        }
    }
}

/** Подсказка под полем; когда у поля ошибка, её текст важнее. */
@Composable
private fun Hint(spec: NumberInput, error: String?) {
    val hint = spec.hint
    if (hint != null && error == null) Text(hint, style = MaterialTheme.typography.bodySmall)
}

/** Ошибки могут быть выше экрана, поэтому под кнопкой говорим об этом отдельно. */
@Composable
private fun ErrorNote() {
    Text("Проверьте поля, отмеченные красным.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun UsageResult(u: Yarn.Usage) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Нужно ${u.skeins} ${plural(u.skeins, "моток", "мотка", "мотков")}",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text("Это ${gramsText(u.grams)} с запасом ${num(u.reservePercent)} %.", style = MaterialTheme.typography.titleMedium)
            Text("Без запаса: ${gramsText(u.baseGrams)}. Площадь изделия: ${num(u.areaCm2)} см².", style = MaterialTheme.typography.bodyMedium)
            u.meters?.let { Text("Нити уйдёт около ${num(it)} м.", style = MaterialTheme.typography.bodyMedium) }
            u.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun ReplaceResult(r: Yarn.Replacement) {
    val warn = r.differsTooMuch
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (warn) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Новой пряжи: ${gramsText(r.newGrams)}", style = MaterialTheme.typography.headlineMedium)
            r.newSkeins?.let {
                Text("Это $it ${plural(it, "моток", "мотка", "мотков")}.", style = MaterialTheme.typography.titleMedium)
            }
            Text("Нити нужно около ${num(r.neededMeters)} м.", style = MaterialTheme.typography.bodyMedium)
            r.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
