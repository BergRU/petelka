// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.projects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.widget.Toast
import io.github.bergru.petelka.engine.Patterns
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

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
 * Проекты в одном JSON-файле во внутренней памяти приложения.
 * Список живёт в памяти как неизменяемая копия; под короткой блокировкой он только заменяется.
 * Запись на диск идёт в отдельном потоке через [AtomicFile]. Битый файл не роняет приложение:
 * копия остаётся как `projects.json.bad-<время>`. Ошибка чтения (не порча) файл не трогает.
 */
object ProjectStore {
    const val MAX_ROW = 99_999
    const val MAX_NAME = 80
    const val MAX_NOTES = 5000
    const val SAVE_FAILED = "Не удалось сохранить: мало места на телефоне."

    private const val FILE = "projects.json"
    private const val PHOTO_DIR = "project_photos"
    private val PHOTO_NAME = Regex("^[0-9a-f-]{36}\\.jpg$")

    private val lock = Any()
    private var cache: List<Project>? = null
    private val callbackLock = Any()
    private val callbacks = ArrayList<(Boolean) -> Unit>()
    private val pending = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastErrorToast = 0L
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "petelka-projects-io").apply { isDaemon = true } }

    fun list(context: Context): List<Project> = synchronized(lock) { load(context) } ?: emptyList()

    fun get(context: Context, id: String): Project? = list(context).firstOrNull { it.id == id }

    /** Название по умолчанию: «<изделие> от <дата>». */
    fun defaultName(patternId: String, createdAt: Long = System.currentTimeMillis()): String {
        val date = SimpleDateFormat("dd.MM.yyyy", Locale.forLanguageTag("ru")).format(Date(createdAt))
        return "${Patterns.byId(patternId)?.title ?: "Проект"} от $date"
    }

    /** false — файл проектов не удалось прочитать (а не «проектов нет»). */
    fun isReadable(context: Context): Boolean = synchronized(lock) { load(context) } != null

    /**
     * Создаёт проект и сразу возвращает его (null — хранилище не читается). [onDone] — в главном потоке:
     * записано на диск или нет; при неудаче проект убирается из списка.
     */
    fun create(context: Context, patternId: String, name: String, values: Map<String, String>, onDone: (Boolean) -> Unit): Project? {
        val p = Project(UUID.randomUUID().toString(), patternId, name.take(MAX_NAME), values, System.currentTimeMillis())
        val ok = synchronized(lock) {
            val cur = load(context)
            if (cur == null) false else { cache = listOf(p) + cur; true }
        }
        if (!ok) { main.post { onDone(false) }; return null }
        scheduleWrite(context) { saved ->
            if (!saved) synchronized(lock) { cache = cache?.filter { it.id != p.id } }
            onDone(saved)
        }
        return p
    }

    /**
     * Меняет проект [id] функцией над актуальным значением (устаревшая копия экрана не затрёт чужие поля).
     * Возвращает новое значение или null, если проекта нет.
     */
    fun update(context: Context, id: String, f: (Project) -> Project): Project? {
        var result: Project? = null
        synchronized(lock) {
            val cur = load(context) ?: return null
            val i = cur.indexOfFirst { it.id == id }
            if (i < 0) return null
            val old = cur[i]
            val np = f(old).let {
                it.copy(
                    id = old.id,
                    name = it.name.take(MAX_NAME),
                    notes = it.notes.take(MAX_NOTES),
                    row = it.row.coerceIn(1, MAX_ROW),
                    repeats = it.repeats.coerceIn(0, MAX_ROW),
                )
            }
            cache = cur.toMutableList().also { l -> l[i] = np }
            result = np
        }
        scheduleWrite(context, null)
        return result
    }

    fun delete(context: Context, id: String) {
        var removed: Project? = null
        synchronized(lock) {
            val cur = load(context) ?: return
            removed = cur.firstOrNull { it.id == id }
            if (removed != null) cache = cur.filter { it.id != id }
        }
        val p = removed ?: return
        // файлы фото удаляем только после того, как список без проекта записан
        scheduleWrite(context) { ok -> if (ok) p.photos.forEach { photoFile(context, it)?.delete() } }
    }

    /** Файл фото по имени. Имя проверяется, путь обязан лежать внутри папки фото. */
    fun photoFile(context: Context, name: String): File? {
        if (!PHOTO_NAME.matches(name)) return null
        val dir = File(context.filesDir, PHOTO_DIR)
        val f = File(dir, name)
        return try {
            if (f.canonicalFile.parentFile == dir.canonicalFile) f else null
        } catch (e: IOException) {
            null
        }
    }

    /**
     * Копирует выбранную картинку в память приложения: учитывает поворот из EXIF, уменьшает до 1600 пикселей.
     * Тяжёлая работа идёт без блокировки; вызывать не из главного потока.
     */
    fun addPhoto(context: Context, projectId: String, uri: Uri): Boolean {
        if (get(context, projectId) == null) return false
        var tmp: File? = null
        try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val big = maxOf(bounds.outWidth, bounds.outHeight)
            if (big <= 0) return false
            var sample = 1
            while (big / sample > 3200) sample *= 2
            val bmp = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return false
            val orientation = try {
                resolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (e: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val m = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(-90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(-90f)
            }
            val scale = 1600f / maxOf(bmp.width, bmp.height)
            if (scale < 1f) m.postScale(scale, scale)
            val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)

            val name = UUID.randomUUID().toString() + ".jpg"
            val file = photoFile(context, name) ?: return false
            file.parentFile?.mkdirs()
            tmp = File(file.parentFile, "$name.tmp")
            val ok = FileOutputStream(tmp).use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (!ok || !tmp.renameTo(file)) return false
            tmp = null
            val saved = update(context, projectId) { it.copy(photos = it.photos + name) }
            if (saved == null) { file.delete(); return false }
            return true
        } catch (e: Exception) {
            return false
        } catch (e: OutOfMemoryError) {
            return false
        } finally {
            tmp?.delete()
        }
    }

    fun removePhoto(context: Context, projectId: String, name: String) {
        update(context, projectId) { it.copy(photos = it.photos - name) } ?: return
        // файл удаляем только после записи списка
        scheduleWrite(context) { ok -> if (ok) photoFile(context, name)?.delete() }
    }

    /** Картинка для списка фото (~[maxSide] пикселей) или null, если файла нет или он не читается. */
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
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    // ───────────── файл ─────────────

    /** Вызывать под [lock]. null — файл не удалось прочитать (повторим при следующем обращении). */
    private fun load(context: Context): List<Project>? {
        cache?.let { return it }
        val dir = context.filesDir
        val af = AtomicFile(File(dir, FILE))
        val bytes = try {
            af.readFully()
        } catch (e: FileNotFoundException) {
            cache = emptyList()
            return cache
        } catch (e: IOException) {
            return null
        }
        val list = ArrayList<Project>()
        try {
            val arr = JSONObject(String(bytes, Charsets.UTF_8)).getJSONArray("projects")
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val p = try { arr.optJSONObject(i)?.let { parse(it) } } catch (e: Exception) { null } ?: continue
                if (seen.add(p.id)) list.add(p)
            }
        } catch (e: JSONException) {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                File(dir, "$FILE.bad-$stamp").writeBytes(bytes)
            } catch (_: Exception) {
                // копию сохранить не удалось: файл не затираем, считаем, что он не прочитан
                return null
            }
            list.clear()
        }
        cache = list
        return list
    }

    private fun parse(o: JSONObject): Project? {
        val id = o.optString("id")
        val patternId = o.optString("patternId")
        if (id.isBlank() || id == "null" || patternId.isBlank() || patternId == "null") return null
        val vals = o.optJSONObject("values")
        val values = vals?.keys()?.asSequence()?.associateWith { vals.optString(it) }.orEmpty()
        val photosArr = o.optJSONArray("photos")
        val photos = (0 until (photosArr?.length() ?: 0)).map { photosArr!!.optString(it) }.filter { PHOTO_NAME.matches(it) }.distinct()
        val created = o.optLong("createdAt")
        val name = o.optString("name").trim().takeIf { it.isNotEmpty() && it != "null" }?.take(MAX_NAME)
            ?: defaultName(patternId, if (created > 0) created else System.currentTimeMillis())
        val notes = o.optString("notes").takeIf { it != "null" }.orEmpty().take(MAX_NOTES)
        return Project(
            id = id, patternId = patternId, name = name, values = values, createdAt = created,
            row = o.optInt("row", 1).coerceIn(1, MAX_ROW),
            repeats = o.optInt("repeats", 0).coerceIn(0, MAX_ROW),
            notes = notes, photos = photos,
        )
    }

    /** Ставит запись последней копии списка в очередь. [onDone] — в главном потоке; без него ошибка показывается сама. */
    private fun scheduleWrite(context: Context, onDone: ((Boolean) -> Unit)?) {
        val app = context.applicationContext
        if (onDone != null) synchronized(callbackLock) { callbacks.add(onDone) }
        // частые изменения склеиваются: уже поставленная запись возьмёт самую свежую копию
        if (!pending.compareAndSet(false, true)) return
        io.execute {
            pending.set(false)
            val cbs = synchronized(callbackLock) { callbacks.toList().also { callbacks.clear() } }
            val ok = try {
                val snap = synchronized(lock) { cache }
                snap != null && writeFile(app, snap)
            } catch (t: Throwable) {
                false
            }
            main.post {
                cbs.forEach { it(ok) }
                val now = System.currentTimeMillis()
                if (!ok && cbs.isEmpty() && now - lastErrorToast > 5000) {
                    lastErrorToast = now
                    Toast.makeText(app, SAVE_FAILED, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun writeFile(context: Context, all: List<Project>): Boolean {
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
        val bytes = JSONObject().put("version", 1).put("projects", arr).toString().toByteArray(Charsets.UTF_8)
        val af = AtomicFile(File(context.filesDir, FILE))
        var out: FileOutputStream? = null
        return try {
            out = af.startWrite()
            out.write(bytes)
            af.finishWrite(out)
            true
        } catch (e: IOException) {
            if (out != null) af.failWrite(out)
            false
        }
    }
}
