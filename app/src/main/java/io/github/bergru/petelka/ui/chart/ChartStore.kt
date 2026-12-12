// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import android.content.Context
import io.github.bergru.petelka.engine.chart.Chart
import io.github.bergru.petelka.engine.chart.ChartCodec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Сохранённая схема. [row] — отмеченный ряд (с 1, 0 — не отмечен), [fabricWidth] — ширина изделия
 * в петлях для повтора раппорта (0 — не задана).
 */
data class SavedChart(
    val id: String,
    val name: String,
    val chart: Chart,
    val row: Int = 0,
    val fabricWidth: Int = 0,
) {
    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}

/** Хранение схем одним JSON-файлом во внутренней папке приложения. */
object ChartStore {
    private const val FILE = "charts.json"
    const val MAX_NAME = 60

    /** Имя для показа: без управляющих символов, не длиннее [MAX_NAME]. */
    fun cleanName(raw: String): String =
        raw.filter { !it.isISOControl() }.trim().take(MAX_NAME).ifEmpty { "Без названия" }

    /** Безопасная часть имени файла из id: только буквы, цифры и дефис. */
    fun safeId(id: String): String = id.filter { it.isLetterOrDigit() && it.code < 128 || it == '-' }.take(40).ifEmpty { "chart" }

    fun toJson(list: List<SavedChart>): String {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("data", ChartCodec.encode(s.chart))
                    .put("row", s.row).put("width", s.fabricWidth),
            )
        }
        return JSONObject().put("version", 1).put("charts", arr).toString()
    }

    /** Безопасный id из файла: короткий, только буквы, цифры и дефис; иначе null (будет выдан новый). */
    private fun cleanId(raw: String?): String? =
        raw?.takeIf { it.isNotEmpty() && it.length <= 64 && it.all { c -> c.isLetterOrDigit() && c.code < 128 || c == '-' } }

    /** Разбор файла. Битая схема пропускается, остальные остаются. Совсем битый файл — исключение. */
    fun fromJson(text: String): List<SavedChart> {
        val arr = JSONObject(text).getJSONArray("charts")
        val out = mutableListOf<SavedChart>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val chart = (if (o.isNull("data")) null else ChartCodec.decode(o.optString("data"))) ?: continue
            var id = cleanId(if (o.isNull("id")) null else o.optString("id")) ?: SavedChart.newId()
            if (out.any { it.id == id }) id = SavedChart.newId()
            out += SavedChart(
                id = id,
                name = cleanName(if (o.isNull("name")) "" else o.optString("name")),
                chart = chart,
                row = o.optInt("row", 0).coerceIn(0, chart.height),
                fabricWidth = o.optInt("width", 0).coerceIn(0, 10_000),
            )
        }
        return out
    }

    /**
     * Итог чтения. [canSave] = false, если файл есть, но прочитать его не удалось (ошибка чтения, а не порча):
     * тогда сохранять нельзя, иначе пустой список затёр бы целые схемы.
     */
    class Loaded(val charts: List<SavedChart>, val canSave: Boolean)

    @Synchronized
    fun load(context: Context): Loaded {
        val file = File(context.filesDir, FILE)
        if (!file.exists()) return Loaded(emptyList(), true)
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            return Loaded(emptyList(), false)
        }
        return try {
            Loaded(fromJson(text), true)
        } catch (e: JSONException) {
            // Файл испорчен: откладываем копию с меткой времени, чтобы не затереть без следа.
            runCatching { file.copyTo(File(context.filesDir, "$FILE.bad-${System.currentTimeMillis()}"), overwrite = false) }
            Loaded(emptyList(), true)
        }
    }

    /** Атомарная запись: сначала во временный файл, потом подмена, чтобы обрыв не оставил половину файла. */
    @Synchronized
    fun save(context: Context, list: List<SavedChart>): Boolean = try {
        val target = File(context.filesDir, FILE)
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(toJson(list), Charsets.UTF_8)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        true
    } catch (e: Exception) {
        false
    }
}
