// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.hat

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.Calc
import io.github.bergru.petelka.engine.Field
import io.github.bergru.petelka.engine.fmtCm
import io.github.bergru.petelka.engine.hat.CuffHat
import io.github.bergru.petelka.engine.hat.CuffHatInput
import io.github.bergru.petelka.engine.hat.CuffHatPlan
import io.github.bergru.petelka.engine.hat.Fit
import io.github.bergru.petelka.engine.hat.HEAD_SIZES
import io.github.bergru.petelka.engine.hat.Rib
import io.github.bergru.petelka.engine.parseNumber
import io.github.bergru.petelka.ui.NumberField
import io.github.bergru.petelka.ui.SectionTitle
import io.github.bergru.petelka.ui.TermChips
import io.github.bergru.petelka.ui.TopBar

/** Всё, что человек ввёл в форму шапки. Строки как есть — разбор и проверка в движке. */
class CuffHatFormState(
    stitches: String = "", rows: String = "", head: String = "", depth: String = "", cuff: String = "",
    fit: Fit = Fit.REGULAR, rib: Rib = Rib.RIB_2X2, wedges: Int = 8, sizeTitle: String = "",
) {
    var stitches by mutableStateOf(stitches)
    var rows by mutableStateOf(rows)
    var head by mutableStateOf(head)
    var depth by mutableStateOf(depth)
    var cuff by mutableStateOf(cuff)
    var fit by mutableStateOf(fit)
    var rib by mutableStateOf(rib)
    var wedges by mutableStateOf(wedges)
    var sizeTitle by mutableStateOf(sizeTitle)

    /** Ошибки показываем только после нажатия «Рассчитать», а не пока человек печатает. */
    var errors by mutableStateOf<Map<Field, String>>(emptyMap())

    fun input() = CuffHatInput(
        parseNumber(stitches), parseNumber(rows), parseNumber(head), parseNumber(depth), parseNumber(cuff),
        fit, rib, wedges,
    )

    fun calculate(): Calc<CuffHatPlan> = CuffHat.calculate(input())

    companion object {
        val saver: Saver<CuffHatFormState, Any> = listSaver(
            save = {
                listOf(it.stitches, it.rows, it.head, it.depth, it.cuff, it.fit.name, it.rib.name, "${it.wedges}", it.sizeTitle)
            },
            restore = {
                CuffHatFormState(
                    it[0], it[1], it[2], it[3], it[4], Fit.valueOf(it[5]), Rib.valueOf(it[6]), it[7].toInt(), it[8],
                )
            },
        )
    }
}

@Composable
fun rememberCuffHatFormState(): CuffHatFormState =
    rememberSaveable(saver = CuffHatFormState.saver) { CuffHatFormState() }

@Composable
fun CuffHatForm(state: CuffHatFormState, onBack: () -> Unit, onCalculated: () -> Unit) {
    Scaffold(topBar = { TopBar("Шапка с отворотом", onBack) }) { pad ->
        Column(
            Modifier
                .padding(pad)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SectionTitle("1. Плотность вязания")
            Text(
                "Свяжите образец резинкой или гладью той пряжей, которой будете вязать шапку, " +
                    "и посчитайте петли и ряды в 10 см.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(4.dp))
            TermChips(listOf("gauge"))
            NumberField("Петель в 10 см", state.stitches, { state.stitches = it }, "петель", state.errors[Field.GAUGE_STITCHES])
            NumberField("Рядов в 10 см", state.rows, { state.rows = it }, "рядов", state.errors[Field.GAUGE_ROWS])

            SectionTitle("2. Размер")
            SizePicker(state)
            NumberField("Обхват головы", state.head, { state.head = it; state.sizeTitle = "" }, "см", state.errors[Field.HEAD])
            Text(
                "Сантиметровую ленту ведите по лбу над бровями и по самой выпуклой части затылка.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NumberField("Глубина шапки", state.depth, { state.depth = it; state.sizeTitle = "" }, "см", state.errors[Field.DEPTH])
            Text(
                "От линии бровей через макушку до верха головы. Отворот сюда не входит.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NumberField("Ширина отворота", state.cuff, { state.cuff = it; state.sizeTitle = "" }, "см", state.errors[Field.CUFF])

            SectionTitle("3. Фасон")
            Text("Как сидит", style = MaterialTheme.typography.labelLarge)
            Choice(Fit.entries, state.fit, { it.title }) { state.fit = it }
            Spacer(Modifier.height(12.dp))
            Text("Резинка отворота", style = MaterialTheme.typography.labelLarge)
            Choice(Rib.entries, state.rib, { it.title }) { state.rib = it }
            Spacer(Modifier.height(12.dp))
            Text("Клиньев на макушке", style = MaterialTheme.typography.labelLarge)
            Choice(CuffHat.WEDGE_CHOICES, state.wedges, { "$it" }) { state.wedges = it }
            Text(
                "Чем больше клиньев, тем круглее и ниже макушка. Для начала хорошо подходит 8.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))
            if (state.errors.isNotEmpty()) {
                Text(
                    "Проверьте поля, отмеченные красным.",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Button(
                onClick = {
                    when (val r = state.calculate()) {
                        is Calc.Ok -> { state.errors = emptyMap(); onCalculated() }
                        is Calc.Invalid -> state.errors = r.errors
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Рассчитать") }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SizePicker(state: CuffHatFormState) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(state.sizeTitle.ifEmpty { "Подставить размер по возрасту" })
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            HEAD_SIZES.forEach { size ->
                DropdownMenuItem(
                    text = { Text("${size.title} — ${fmtCm(size.headCm)} см") },
                    onClick = {
                        state.head = fmtCm(size.headCm)
                        state.depth = fmtCm(size.depthCm)
                        state.cuff = fmtCm(size.cuffCm)
                        state.sizeTitle = size.title
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(label(option)) }
        }
    }
}
