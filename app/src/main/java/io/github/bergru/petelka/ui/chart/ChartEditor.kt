// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bergru.petelka.engine.chart.Chart
import io.github.bergru.petelka.engine.chart.ChartSymbol
import io.github.bergru.petelka.engine.chart.ChartSymbols
import io.github.bergru.petelka.engine.chart.Mode
import io.github.bergru.petelka.engine.chart.Technique
import io.github.bergru.petelka.engine.parseNumber
import io.github.bergru.petelka.ui.NumberField
import io.github.bergru.petelka.ui.TermChips
import io.github.bergru.petelka.ui.TopBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Tool { SYMBOL, COLOR, ERASE }
private enum class View { GRID, WORDS }

/** Цвета, из которых можно выбрать для палитры жаккарда. */
private val PRESET_COLORS = listOf(
    0xFFF3E9DC, 0xFFFFFFFF, 0xFF3A2A22, 0xFFB4532F, 0xFFD9A441, 0xFF5D6B3A,
    0xFF2F6F8F, 0xFF7B4B94, 0xFFC94C6B, 0xFF8C8C8C, 0xFF1F3A5F, 0xFF9CC5A1,
).map { it.toInt() }

/** Редактор одной схемы: сетка, знаки, цвета, отмена, параметры, описание словами, картинка. */
@Composable
fun ChartEditor(initial: SavedChart, onSave: (SavedChart) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(initial) }
    val latest by rememberUpdatedState(saved)
    val onSaveNow by rememberUpdatedState(onSave)
    val history = remember { mutableStateListOf<Chart>() }
    var pending by remember { mutableStateOf<Chart?>(null) }

    // выбор инструмента и цвета переживает поворот экрана
    var view by rememberSaveable { mutableStateOf(View.GRID) }
    var tool by rememberSaveable { mutableStateOf(Tool.SYMBOL) }
    var moveMode by rememberSaveable { mutableStateOf(false) }
    var symbolId by rememberSaveable { mutableStateOf(ChartSymbols.default(initial.chart.technique).id) }
    var colorIdx by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var hint by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) } // params, colors, picture, symbol

    // Автосохранение: через полсекунды после последней правки и при выходе с экрана.
    LaunchedEffect(saved) {
        delay(500)
        onSaveNow(saved)
    }
    DisposableEffect(Unit) { onDispose { onSaveNow(latest) } }

    val chart = saved.chart
    fun setChart(c: Chart) { saved = saved.copy(chart = c) }
    /** Выбранный знак, если он подходит технике схемы; иначе основной (бывает после отмены смены техники). */
    fun currentSymbol(): ChartSymbol {
        val tech = saved.chart.technique
        return ChartSymbols[symbolId]?.takeIf { ChartSymbols.fits(it, tech) } ?: ChartSymbols.default(tech)
    }

    fun commit(c: Chart) {
        if (c == saved.chart) return
        history.add(saved.chart)
        if (history.size > 100) history.removeAt(0)
        setChart(c)
    }

    fun applyCell(x: Int, y: Int) {
        // всегда к актуальной схеме, а не к той, что была при последней перерисовке: быстрые касания не теряются
        val c = saved.chart
        val n = when (tool) {
            Tool.SYMBOL -> {
                val s = currentSymbol()
                if (!c.fitsAt(x, s.id)) {
                    hint = "«${s.title}» занимает ${s.width} клетки в ряд, начиная с нажатой и вправо. Нажмите левее."
                    c
                } else { hint = null; c.place(x, y, s.id, colorIdx.coerceIn(c.palette.indices)) }
            }
            Tool.COLOR -> c.paint(x, y, colorIdx.coerceIn(c.palette.indices))
            Tool.ERASE -> c.erase(x, y)
        }
        if (n != c) {
            pending?.let { history.add(it); if (history.size > 100) history.removeAt(0) }
            pending = null
            setChart(n)
        }
    }

    val symbolNow = currentSymbol()

    Scaffold(topBar = { TopBar(saved.name, onClose) }) { pad ->
        Column(Modifier.padding(pad)) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(view == View.GRID, { view = View.GRID }, { Text("Сетка") })
                FilterChip(view == View.WORDS, { view = View.WORDS }, { Text("Словами") })
            }
            if (view == View.WORDS) {
                ChartWords(saved, onChange = { saved = it }, modifier = Modifier.weight(1f))
            } else {
              // панели над сеткой прокручиваются: в альбомной ориентации иначе сетке не остаётся места
              Column(Modifier.heightIn(max = if (landscape) 130.dp else 340.dp).verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
                        onClick = { history.removeLastOrNull()?.let { setChart(it) } },
                        enabled = history.isNotEmpty(),
                        label = { Text("Отменить") },
                    )
                    FilterChip(moveMode, { moveMode = !moveMode }, { Text("Двигать схему") })
                    AssistChip(onClick = { dialog = "colors" }, label = { Text("Цвета") })
                    AssistChip(onClick = { dialog = "params" }, label = { Text("Размер и способ") })
                    AssistChip(onClick = { dialog = "picture" }, label = { Text("Картинка") })
                }
                Row(
                    Modifier.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(tool == Tool.SYMBOL, { tool = Tool.SYMBOL }, { Text("Знаки") })
                    FilterChip(tool == Tool.COLOR, { tool = Tool.COLOR }, { Text("Закрасить") })
                    FilterChip(tool == Tool.ERASE, { tool = Tool.ERASE }, { Text("Ластик") })
                }
                if (tool == Tool.SYMBOL) {
                    LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(ChartSymbols.forTechnique(chart.technique), key = { it.id }) { s ->
                            SymbolTile(s, chart.palette[colorIdx.coerceIn(chart.palette.indices)], s.id == symbolNow.id) { symbolId = s.id; hint = null }
                        }
                    }
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(symbolNow.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { dialog = "symbol" }) { Text("Что это?") }
                    }
                }
                if (tool != Tool.ERASE) {
                    Row(
                        Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Цвет:", style = MaterialTheme.typography.bodyMedium)
                        chart.palette.forEachIndexed { i, argb ->
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(Color(argb))
                                    .border(
                                        if (i == colorIdx) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        CircleShape,
                                    )
                                    .clickable { colorIdx = i },
                                contentAlignment = Alignment.Center,
                            ) { Text(Chart.colorName(i), color = inkFor(argb), style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
                // отметка ряда
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (saved.row in 1..chart.height) "Вы на ряду ${saved.row}" else "Ряд не отмечен (нажмите на номер ряда)",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { saved = saved.copy(row = (saved.row - 1).coerceAtLeast(0)) }, enabled = saved.row > 0) { Text("−") }
                    TextButton(onClick = { saved = saved.copy(row = (saved.row + 1).coerceAtMost(chart.height)) }, enabled = saved.row < chart.height) { Text("+") }
                }
                if (tool == Tool.ERASE) {
                    Text(
                        "Ластик возвращает основной знак. Если нажать на косу, сотрётся вся коса целиком.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
              }
                hint?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall) }
                ChartGrid(
                    chart = chart,
                    markedRow = saved.row,
                    moveMode = moveMode,
                    onGestureStart = { pending = saved.chart },
                    onCell = ::applyCell,
                    onRow = { r -> saved = saved.copy(row = if (saved.row == r) 0 else r) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                val issues = remember(chart) { chart.validate() }
                if (issues.isNotEmpty()) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        issues.take(2).forEach {
                            Text(
                                "Ряд ${it.row}: ${it.message}",
                                color = if (it.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall, maxLines = 3,
                            )
                        }
                        if (issues.size > 2) Text("…и ещё ${issues.size - 2}. Они видны в режиме «Словами».", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    when (dialog) {
        "symbol" -> AlertDialog(
            onDismissRequest = { dialog = null },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Понятно") } },
            title = { Text(symbolNow.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(symbolNow.explain)
                    symbolNow.termKey?.let { TermChips(listOf(it)) }
                }
            },
        )
        "colors" -> ColorsDialog(chart.palette, onDismiss = { dialog = null }) { palette, map ->
            commit(chart.withPalette(palette, map))
            colorIdx = map.getOrNull(colorIdx)?.coerceIn(palette.indices) ?: 0
        }
        "params" -> ParamsDialog(chart, onDismiss = { dialog = null }) { n ->
            commit(n)
            saved = saved.copy(row = saved.row.coerceAtMost(n.height))
        }
        "picture" -> AlertDialog(
            onDismissRequest = { dialog = null },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Закрыть") } },
            title = { Text("Картинка схемы") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (busy) "Готовлю картинку…" else "Схема превратится в картинку с номерами рядов и петель.")
                    Button(
                        enabled = !busy,
                        onClick = { val s = saved; busy = true; scope.launch { ChartExport.share(context, s); busy = false; dialog = null } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Поделиться") }
                    if (ChartExport.canSaveToGallery) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = { val s = saved; busy = true; scope.launch { ChartExport.saveToGallery(context, s); busy = false; dialog = null } },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Сохранить в галерею") }
                    } else {
                        Text("Чтобы сохранить, выберите в окне «Поделиться» пункт сохранения в файлы.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
        )
    }
}

@Composable
private fun SymbolTile(s: ChartSymbol, bgArgb: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.clip(shape)
            .border(if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape)
            .clickable(onClick = onClick).padding(3.dp),
    ) {
        SymbolPicture(s, Color(bgArgb), inkFor(bgArgb), cell = 40.dp)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ColorsDialog(palette: List<Int>, onDismiss: () -> Unit, onApply: (palette: List<Int>, map: List<Int>) -> Unit) {
    // каждый цвет помнит свой прежний номер (или -1, если он новый): по ним пересчитываются клетки схемы
    var entries by remember { mutableStateOf(palette.mapIndexed { i, c -> i to c }) }
    var sel by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val map = palette.indices.map { old -> entries.indexOfFirst { it.first == old }.takeIf { it >= 0 } ?: 0 }
                onApply(entries.map { it.second }, map)
                onDismiss()
            }) { Text("Готово") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        title = { Text("Цвета схемы") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Для жаккарда: до ${Chart.MAX_COLORS} цветов ниток. Нажмите на цвет, чтобы его поменять. " +
                        "Если убрать цвет, его клетки станут цветом А.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    entries.forEachIndexed { i, (_, argb) ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(Color(argb))
                                .border(BorderStroke(if (i == sel) 3.dp else 1.dp, if (i == sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline), CircleShape)
                                .clickable { sel = i },
                            contentAlignment = Alignment.Center,
                        ) { Text(Chart.colorName(i), color = inkFor(argb)) }
                    }
                }
                Text("Выбрать для цвета ${Chart.colorName(sel)}:", style = MaterialTheme.typography.bodyMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESET_COLORS.forEach { p ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(p)).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape)
                                .clickable { entries = entries.toMutableList().also { it[sel] = it[sel].first to p } },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { entries = entries + (-1 to PRESET_COLORS[(entries.size + 3) % PRESET_COLORS.size]); sel = entries.size - 1 },
                        enabled = entries.size < Chart.MAX_COLORS,
                    ) { Text("Добавить цвет") }
                    OutlinedButton(
                        onClick = { entries = entries.toMutableList().also { it.removeAt(sel) }; sel = sel.coerceAtMost(entries.size - 1) },
                        enabled = entries.size > 1,
                    ) { Text("Убрать цвет") }
                }
            }
        },
    )
}

@Composable
private fun ParamsDialog(chart: Chart, onDismiss: () -> Unit, onApply: (Chart) -> Unit) {
    var w by remember { mutableStateOf(chart.width.toString()) }
    var h by remember { mutableStateOf(chart.height.toString()) }
    var technique by remember { mutableStateOf(chart.technique) }
    var mode by remember { mutableStateOf(chart.mode) }
    val wi = parseNumber(w)?.toInt()
    val hi = parseNumber(h)?.toInt()
    val wErr = if (wi == null || wi !in 1..Chart.MAX_WIDTH) "От 1 до ${Chart.MAX_WIDTH} клеток" else null
    val hErr = if (hi == null || hi !in 1..Chart.MAX_HEIGHT) "От 1 до ${Chart.MAX_HEIGHT} рядов" else null
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = wErr == null && hErr == null,
                onClick = {
                    onApply(chart.resized(wi!!, hi!!).withTechnique(technique).withMode(mode))
                    onDismiss()
                },
            ) { Text("Применить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        title = { Text("Размер и способ вязания") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Ширина (петель)", w, { w = it.filter { c -> c.isDigit() } }, "", wErr)
                NumberField("Высота (рядов)", h, { h = it.filter { c -> c.isDigit() } }, "", hErr)
                Text("Если сделать схему меньше, лишние клетки слева и сверху пропадут. Это можно отменить кнопкой «Отменить».", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Technique.entries.forEach { t -> FilterChip(technique == t, { technique = t }, { Text(t.title) }) }
                }
                Column {
                    Mode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.title) }, modifier = Modifier.padding(bottom = 4.dp)) }
                }
                if (technique != chart.technique) {
                    Text("Знаки другой техники заменятся основным знаком.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}
