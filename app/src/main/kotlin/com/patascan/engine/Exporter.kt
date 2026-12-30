package com.patascan.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import com.patascan.core.export.Paper
import com.patascan.core.export.PdfOptions
import com.patascan.core.export.PdfPage
import com.patascan.core.export.PdfWriter
import com.patascan.core.export.SheetData
import com.patascan.core.export.SheetWriter
import com.patascan.core.export.SlideWriter
import com.patascan.core.export.TextBlock
import com.patascan.core.export.WordPage
import com.patascan.core.export.WordWriter
import com.patascan.data.Library
import com.patascan.data.Page
import com.patascan.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** How hard pictures are pressed when a smaller file is wanted. */
enum class Squeeze(val label: String, val detail: String, val maxSide: Int, val quality: Int) {
    NONE("Best quality", "Pages as they were scanned", Int.MAX_VALUE, 0),
    LIGHT("Good quality", "Fine for printing", 2480, 72),
    MEDIUM("Smaller file", "Fine for email and screens", 1754, 60),
    STRONG("Smallest file", "Readable, with less detail", 1240, 48),
}

/** Makes the files that leave the app. They are written to a folder that is emptied every day. */
class Exporter(private val context: Context, private val library: Library, private val prefs: Prefs, private val reader: Reader) {

    private val home = File(context.cacheDir, "exports")

    /** Removes yesterday's files. Newer ones may still be in use by the app they were shared with. */
    fun tidy() {
        val limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        home.listFiles()?.forEach { if (it.lastModified() < limit) it.deleteRecursively() }
    }

    private fun folder() = File(home, Library.newId()).apply { mkdirs() }

    private fun fileName(title: String) = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trim('.').take(80).ifEmpty { "PataScan" }

    suspend fun pdf(
        title: String,
        pages: List<Page>,
        step: Jobs.Step,
        paper: Paper = prefs.now.paper,
        password: String? = null,
        squeeze: Squeeze = Squeeze.NONE,
        searchable: Boolean = false,
    ): Outcome = withContext(Dispatchers.IO) {
        val texts = when {
            searchable -> reader.read(pages) { step.at(it * 0.8f, reading(it, pages.size)) }
            else -> pages.map { library.reading(it) }
        }
        val dir = folder()
        val file = File(dir, fileName(title) + ".pdf")
        val parts = pages.mapIndexed { i, p ->
            PdfPage({ squeezed(p, squeeze).inputStream() }, texts[i]?.text?.placed().orEmpty())
        }
        file.outputStream().buffered(1 shl 16).use { out ->
            PdfWriter.write(out, parts, PdfOptions(title, paper, password = password)) { i ->
                ensureActive()
                step.at((if (searchable) 0.8f else 0f) + (if (searchable) 0.2f else 1f) * i / pages.size, "Page ${i + 1} of ${pages.size}")
            }
        }
        val note = if (squeeze == Squeeze.NONE) null else {
            val before = pages.sumOf { library.picture(it).length() }
            "${Sizes.text(before)} before, ${Sizes.text(file.length())} now"
        }
        Outcome(if (password == null) "PDF is ready" else "Locked PDF is ready", listOf(file), "application/pdf", note, locked = password != null)
    }

    private fun squeezed(page: Page, squeeze: Squeeze): ByteArray {
        val source = library.picture(page)
        if (squeeze == Squeeze.NONE) return source.readBytes()
        val out = java.io.ByteArrayOutputStream()
        Images.loadOwn(source, squeeze.maxSide).compress(Bitmap.CompressFormat.JPEG, squeeze.quality, out)
        // Pressing a page that is small already can make it larger; keep the smaller one.
        return if (out.size() < source.length()) out.toByteArray() else source.readBytes()
    }

    suspend fun images(title: String, pages: List<Page>, step: Jobs.Step): Outcome = withContext(Dispatchers.IO) {
        val dir = folder()
        val files = pages.mapIndexed { i, p ->
            ensureActive()
            step.at(i.toFloat() / pages.size, "Page ${i + 1} of ${pages.size}")
            val name = if (pages.size == 1) fileName(title) else "${fileName(title)} ${"%02d".format(i + 1)}"
            library.picture(p).copyTo(File(dir, "$name.jpg"))
        }
        Outcome(if (files.size == 1) "Image is ready" else "${files.size} images are ready", files, "image/jpeg")
    }

    /** All pages below each other in one tall picture; very long documents become several. */
    suspend fun longImage(title: String, pages: List<Page>, step: Jobs.Step): Outcome = withContext(Dispatchers.IO) {
        val heights = pages.map { max(1, (it.height.toFloat() / it.width * LONG_WIDTH).roundToInt()) }
        val groups = ArrayList<MutableList<Int>>()
        var sum = 0
        for (i in pages.indices) {
            if (groups.isEmpty() || sum + heights[i] > LONG_HEIGHT) {
                groups += mutableListOf<Int>()
                sum = 0
            }
            groups.last() += i
            sum += heights[i]
        }
        val dir = folder()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val files = groups.mapIndexed { g, members ->
            val sheet = createBitmap(LONG_WIDTH, members.sumOf { heights[it] })
            val canvas = Canvas(sheet).apply { drawColor(Color.WHITE) }
            var y = 0f
            for (i in members) {
                ensureActive()
                step.at(i.toFloat() / pages.size, "Page ${i + 1} of ${pages.size}")
                val b = Images.loadOwn(library.picture(pages[i]), max(LONG_WIDTH, heights[i]))
                canvas.drawBitmap(b, null, RectF(0f, y, LONG_WIDTH.toFloat(), y + heights[i]), paint)
                y += heights[i]
            }
            val name = fileName(title) + if (groups.size == 1) " long" else " long ${g + 1}"
            File(dir, "$name.jpg").also { Images.saveJpeg(sheet, it, 85) }
        }
        Outcome("Long image is ready", files, "image/jpeg", if (files.size > 1) "Split into ${files.size} images because the document is very long" else null)
    }

    suspend fun word(title: String, pages: List<Page>, withPicture: Boolean, step: Jobs.Step): Outcome = withContext(Dispatchers.IO) {
        val texts = reader.read(pages) { step.at(it * 0.95f, reading(it, pages.size)) }
        if (!withPicture && texts.all { it.text.isEmpty }) throw UserError("No text was found on ${these(pages)}.")
        val file = File(folder(), fileName(title) + ".docx")
        file.outputStream().buffered().use { out ->
            WordWriter.write(out, title, pages.mapIndexed { i, p ->
                WordPage(texts[i].parts(), if (withPicture) ({ squeezed(p, Squeeze.LIGHT) }) else null)
            })
        }
        Outcome("Word file is ready", listOf(file), WORD)
    }

    /** Text that was corrected by hand, one entry for each page. */
    suspend fun wordFrom(title: String, pages: List<String>): Outcome = withContext(Dispatchers.IO) {
        if (pages.all { it.isBlank() }) throw UserError("There is no text yet.")
        val file = File(folder(), fileName(title) + ".docx")
        file.outputStream().buffered().use { out ->
            WordWriter.write(out, title, pages.map { body -> WordPage(body.trim().split(Regex("\\n{2,}")).filter { it.isNotBlank() }.map { TextBlock(it) }) })
        }
        Outcome("Word file is ready", listOf(file), WORD)
    }

    suspend fun excel(title: String, pages: List<Page>, step: Jobs.Step): Outcome = withContext(Dispatchers.IO) {
        val texts = reader.read(pages, table = true) { step.at(it * 0.95f, reading(it, pages.size)) }
        if (texts.all { it.text.isEmpty }) throw UserError("No text was found on ${these(pages)}.")
        val file = File(folder(), fileName(title) + ".xlsx")
        file.outputStream().buffered().use { out ->
            SheetWriter.write(out, title, texts.mapIndexed { i, t -> SheetData("Page ${i + 1}", t.rows(), t.grid != null) })
        }
        Outcome("Excel file is ready", listOf(file), EXCEL)
    }

    suspend fun slides(title: String, pages: List<Page>, step: Jobs.Step): Outcome = withContext(Dispatchers.IO) {
        val file = File(folder(), fileName(title) + ".pptx")
        file.outputStream().buffered().use { out ->
            SlideWriter.write(out, title, pages.map { p -> { squeezed(p, Squeeze.LIGHT) } }) { i ->
                ensureActive()
                step.at(i.toFloat() / pages.size, "Page ${i + 1} of ${pages.size}")
            }
        }
        Outcome("PowerPoint file is ready", listOf(file), SLIDES)
    }

    suspend fun text(title: String, body: String): Outcome = withContext(Dispatchers.IO) {
        val file = File(folder(), fileName(title) + ".txt")
        file.writeText(body)
        Outcome("Text file is ready", listOf(file), "text/plain")
    }

    /** A picture to be printed in a certain size, such as a sheet of ID photos. */
    suspend fun picture(title: String, b: Bitmap, dpi: Int, note: String? = null): Outcome = withContext(Dispatchers.IO) {
        val file = File(folder(), fileName(title) + ".jpg")
        Images.saveJpeg(b, file, 95)
        java.io.RandomAccessFile(file, "rw").use { f ->
            // The header of a JPEG has room for the print resolution, which Android leaves empty.
            val head = ByteArray(18).also { f.readFully(it) }
            if (String(head, 6, 4, Charsets.US_ASCII) == "JFIF") {
                f.seek(13)
                f.write(byteArrayOf(1, (dpi shr 8).toByte(), dpi.toByte(), (dpi shr 8).toByte(), dpi.toByte()))
            }
        }
        Outcome("Image is ready", listOf(file), "image/jpeg", note)
    }

    /** The same picture as a PDF whose page is exactly as large as the sheet should come out of the printer. */
    suspend fun printSheet(title: String, b: Bitmap, dpi: Int): Outcome = withContext(Dispatchers.IO) {
        val jpeg = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        val file = File(folder(), fileName(title) + ".pdf")
        file.outputStream().buffered().use { PdfWriter.write(it, listOf(PdfPage({ jpeg.inputStream() })), PdfOptions(title, dpi = dpi)) }
        Outcome("PDF is ready", listOf(file), "application/pdf", "Print it at 100%, without fitting it to the page")
    }

    private fun reading(done: Float, n: Int) = if (n == 1) "Reading the text" else "Reading page ${(done * n).toInt().coerceAtMost(n - 1) + 1} of $n"

    private fun these(pages: List<Page>) = if (pages.size == 1) "this page" else "these pages"

    private companion object {
        const val LONG_WIDTH = 1240
        const val LONG_HEIGHT = 14_000
        const val WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val SLIDES = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    }
}

object Sizes {
    /** Always in megabytes, so the figure is easy to compare; gigabytes only when it gets that far. */
    fun text(bytes: Long): String {
        val mb = bytes / 1048576.0
        return when {
            mb >= 1024 -> String.format(java.util.Locale.ENGLISH, "%.2f GB", mb / 1024)
            mb >= 100 -> String.format(java.util.Locale.ENGLISH, "%.0f MB", mb)
            mb >= 10 || mb == 0.0 -> String.format(java.util.Locale.ENGLISH, if (mb == 0.0) "0 MB" else "%.1f MB", mb)
            else -> String.format(java.util.Locale.ENGLISH, "%.2f MB", max(0.01, mb))
        }
    }
}
