// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.projects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Сохранённый проект: расчёт изделия и всё, что вы отмечаете по ходу работы. */
data class Project(
    val id: String,
    val patternId: String,
    val name: String,
    val values: Map<String, String>,
    val createdAt: Long,
    val row: Int = 1,
    val repeats: Int = 0,
    val notes: String = "",
    /** Имена файлов фото в папке фото проектов (не пути). */
    val photos: List<String> = emptyList(),
)

/**
 * Проекты в одном JSON-файле во внутренней памяти приложения. Запись атомарная: сначала во
 * временный файл, потом переименование. Битый файл не роняет приложение: копия остаётся как `.bad`.
 */
object ProjectStore {
    private const val FILE = "projects.json"
    private const val PHOTO_DIR = "project_photos"
    private const val MAX_ROW = 99_999
    private val PHOTO_NAME = Regex("^[0-9a-f-]{36}\\.jpg$")

    private var cache: MutableList<Project>? = null

    @Synchronized
    fun list(context: Context): List<Project> = load(context).toList()

    @Synchronized
    fun get(context: Context, id: String): Project? = load(context).firstOrNull { it.id == id }

    @Synchronized
    fun create(context: Context, patternId: String, name: String, values: Map<String, String>): Project {
        val p = Project(UUID.randomUUID().toString(), patternId, name, values, System.currentTimeMillis())
        val all = load(context)
        all.add(0, p)
        persist(context, all)
        return p
    }

    @Synchronized
    fun update(context: Context, project: Project) {
        val all = load(context)
        val i = all.indexOfFirst { it.id == project.id }
        if (i < 0) return
        all[i] = project.copy(row = project.row.coerceIn(1, MAX_ROW), repeats = project.repeats.coerceIn(0, MAX_ROW))
        persist(context, all)
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val all = load(context)
        val p = all.firstOrNull { it.id == id } ?: return
        p.photos.forEach { photoFile(context, it)?.delete() }
        all.remove(p)
        persist(context, all)
    }

    /** Файл фото по имени. Имя проверяется, путь обязан лежать внутри папки фото. */
    fun photoFile(context: Context, name: String): File? {
        if (!PHOTO_NAME.matches(name)) return null
        val dir = File(context.filesDir, PHOTO_DIR)
        val f = File(dir, name)
        return if (f.canonicalFile.parentFile == dir.canonicalFile) f else null
    }

    /** Копирует выбранную картинку в память приложения (уменьшив до 1600 пикселей) и возвращает имя файла. */
    @Synchronized
    fun addPhoto(context: Context, projectId: String, uri: Uri): String? {
        val p = get(context, projectId) ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val big = maxOf(bounds.outWidth, bounds.outHeight)
            if (big <= 0) return null
            var sample = 1
            while (big / sample > 3200) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null
            val scale = 1600f / maxOf(bmp.width, bmp.height)
            val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
            val name = UUID.randomUUID().toString() + ".jpg"
            val file = photoFile(context, name) ?: return null
            file.parentFile?.mkdirs()
            file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            update(context, p.copy(photos = p.photos + name))
            name
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun removePhoto(context: Context, projectId: String, name: String) {
        val p = get(context, projectId) ?: return
        if (name !in p.photos) return
        photoFile(context, name)?.delete()
        update(context, p.copy(photos = p.photos - name))
    }

    /** Маленькая картинка для списка фото. */
    fun thumbnail(context: Context, name: String, maxSide: Int): Bitmap? {
        val f = photoFile(context, name)?.takeIf { it.exists() } ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: Exception) {
            null
        }
    }

    // ───────────── файл ─────────────

    private fun load(context: Context): MutableList<Project> {
        cache?.let { return it }
        val file = File(context.filesDir, FILE)
        val list = mutableListOf<Project>()
        if (file.exists()) {
            try {
                val arr = JSONObject(file.readText()).getJSONArray("projects")
                for (i in 0 until arr.length()) parse(arr.getJSONObject(i))?.let { list.add(it) }
            } catch (e: Exception) {
                try { file.copyTo(File(context.filesDir, "$FILE.bad"), overwrite = true) } catch (_: Exception) {}
                list.clear()
            }
        }
        cache = list
        return list
    }

    private fun parse(o: JSONObject): Project? {
        val id = o.optString("id")
        val patternId = o.optString("patternId")
        if (id.isBlank() || patternId.isBlank()) return null
        val vals = o.optJSONObject("values")
        val values = vals?.keys()?.asSequence()?.associateWith { vals.optString(it) }.orEmpty()
        val photosArr = o.optJSONArray("photos")
        val photos = (0 until (photosArr?.length() ?: 0)).map { photosArr!!.optString(it) }.filter { PHOTO_NAME.matches(it) }
        return Project(
            id = id,
            patternId = patternId,
            name = o.optString("name", "Проект"),
            values = values,
            createdAt = o.optLong("createdAt"),
            row = o.optInt("row", 1).coerceIn(1, MAX_ROW),
            repeats = o.optInt("repeats", 0).coerceIn(0, MAX_ROW),
            notes = o.optString("notes"),
            photos = photos,
        )
    }

    private fun persist(context: Context, all: List<Project>) {
        val arr = JSONArray()
        all.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id).put("patternId", p.patternId).put("name", p.name)
                    .put("values", JSONObject(p.values))
                    .put("createdAt", p.createdAt).put("row", p.row).put("repeats", p.repeats)
                    .put("notes", p.notes).put("photos", JSONArray(p.photos)),
            )
        }
        val text = JSONObject().put("version", 1).put("projects", arr).toString()
        val tmp = File(context.filesDir, "$FILE.tmp")
        val dest = File(context.filesDir, FILE)
        try {
            tmp.writeText(text)
            if (!tmp.renameTo(dest)) {
                dest.delete()
                tmp.renameTo(dest)
            }
        } catch (e: Exception) {
            // память переполнена: проекты остаются в памяти до закрытия приложения
        }
    }
}
