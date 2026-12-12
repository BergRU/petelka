// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui.chart

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import io.github.bergru.petelka.engine.chart.Chart
import io.github.bergru.petelka.engine.chart.ChartSymbols
import io.github.bergru.petelka.engine.chart.Shape
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Картинка схемы: рисуется отдельно от экрана, чтобы получился ровный PNG на белом фоне. */
object ChartExport {
    private const val DIR = "chart-export"
    private const val MAX_SIDE = 4096

    fun render(chart: Chart, title: String): Bitmap {
        val cs = minOf(48f, (MAX_SIDE - 120f) / maxOf(chart.width, chart.height + 3)).coerceAtLeast(8f)
        val gutter = cs * 1.2f
        val head = cs * 1.6f
        val w = (gutter + chart.width * cs + cs * 0.5f).toInt()
        val h = (head + chart.height * cs + cs * 0.5f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFFFFFFF.toInt())
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A2A22.toInt(); textSize = cs * 0.45f; textAlign = Paint.Align.CENTER }
        val titlePaint = Paint(text).apply { textSize = cs * 0.6f; textAlign = Paint.Align.LEFT; isFakeBoldText = true }
        c.drawText(title.take(60), cs * 0.3f, cs * 0.9f, titlePaint)
        val fill = Paint()
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        val solid = Paint(Paint.ANTI_ALIAS_FLAG)
        val grid = Paint().apply { color = 0x55000000; style = Paint.Style.STROKE; strokeWidth = 1f }
        for (y in 0 until chart.height) {
            val top = head + (chart.height - 1 - y) * cs
            c.drawText("${y + 1}", gutter * 0.5f, top + cs * 0.65f, text)
            var x = 0
            while (x < chart.width) {
                val cell = chart.cell(x, y)
                val s = ChartSymbols[cell.symbol]
                val span = if (s != null && s.width > 1 && x + s.width <= chart.width) s.width else 1
                val left = gutter + x * cs
                val argb = chart.palette[cell.color.coerceIn(chart.palette.indices)]
                fill.color = argb
                c.drawRect(RectF(left, top, left + span * cs, top + cs), fill)
                c.drawRect(RectF(left, top, left + span * cs, top + cs), grid)
                if (s != null) {
                    val ink = inkFor(argb).toArgb()
                    line.color = ink; solid.color = ink
                    line.strokeWidth = (cs * 0.08f).coerceAtLeast(1.5f)
                    for (sh in s.shapes) when (sh) {
                        is Shape.Line -> c.drawLine(left + sh.x1 * cs, top + sh.y1 * cs, left + sh.x2 * cs, top + sh.y2 * cs, line)
                        is Shape.Circle ->
                            if (sh.filled) c.drawCircle(left + sh.cx * cs, top + sh.cy * cs, sh.r * cs, solid)
                            else c.drawCircle(left + sh.cx * cs, top + sh.cy * cs, sh.r * cs, line)
                        is Shape.Box -> {
                            solid.alpha = 90
                            c.drawRect(left + sh.x * cs, top + sh.y * cs, left + (sh.x + sh.w) * cs, top + (sh.y + sh.h) * cs, solid)
                            solid.alpha = 255
                        }
                    }
                }
                x += span
            }
        }
        for (x in 0 until chart.width) {
            c.drawText("${chart.columnNumber(x)}", gutter + (x + 0.5f) * cs, head - cs * 0.2f, text)
        }
        return bmp
    }

    private fun exportFile(context: Context, id: String): File {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        return File(dir, "petelka-schema-${ChartStore.safeId(id)}.png")
    }

    /** Нарисовать схему и записать PNG в папку отправки. Тяжёлая работа — звать не с главного потока. */
    private fun writePng(context: Context, saved: SavedChart): File? = try {
        val bmp = render(saved.chart, saved.name)
        val file = exportFile(context, saved.id)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        file
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** Подготовить картинку (в фоне) и показать системное окно «Поделиться». */
    suspend fun share(context: Context, saved: SavedChart) {
        val file = withContext(Dispatchers.Default) { writePng(context, saved) }
        if (file == null) {
            Toast.makeText(context, "Не получилось сделать картинку. Попробуйте схему поменьше.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.charts", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Поделиться схемой").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(context, "Не получилось поделиться картинкой.", Toast.LENGTH_LONG).show()
        }
    }

    /** Сохранить картинку в галерею (папка Pictures/Petelka). Без разрешений это возможно с Android 10. */
    val canSaveToGallery: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    suspend fun saveToGallery(context: Context, saved: SavedChart) {
        if (!canSaveToGallery) return
        val ok = withContext(Dispatchers.Default) {
            var uri: android.net.Uri? = null
            try {
                val bmp = render(saved.chart, saved.name)
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "petelka-schema-${ChartStore.safeId(saved.id).take(8)}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Petelka")
                }
                uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                val target = uri ?: throw IllegalStateException("нет места для картинки")
                val stream = context.contentResolver.openOutputStream(target) ?: throw IllegalStateException("нет доступа")
                stream.use { if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IllegalStateException("не записалось") }
                bmp.recycle()
                true
            } catch (e: Exception) {
                // не оставляем в галерее пустую запись
                uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                false
            } catch (e: OutOfMemoryError) {
                uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                false
            }
        }
        Toast.makeText(
            context,
            if (ok) "Картинка сохранена в галерею" else "Не получилось сохранить картинку. Попробуйте схему поменьше.",
            Toast.LENGTH_LONG,
        ).show()
    }
}
