package com.patascan.engine

import android.content.Context
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel
import com.googlecode.tesseract.android.TessBaseAPI.PageSegMode
import com.patascan.core.imaging.Filters
import com.patascan.core.text.PageText
import com.patascan.core.text.Reading
import com.patascan.core.text.TableReader
import com.patascan.core.text.Word
import com.patascan.data.Library
import com.patascan.data.Page
import com.patascan.data.Prefs
import com.patascan.data.ReadLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Reads Bangla and English text from pages. The language files are part of the app. */
class Reader(private val context: Context, private val library: Library, private val prefs: Prefs) {

    private val turn = Mutex()

    /**
     * Reads every page, using what was read before when the page has not changed since.
     * @param table keep columns apart even when no lines are drawn between them
     */
    suspend fun read(
        pages: List<Page>,
        table: Boolean = false,
        fresh: Boolean = false,
        report: (Float) -> Unit = {},
    ): List<Reading> = withContext(Dispatchers.Default) {
        turn.withLock {
            var engine: Engine? = null
            try {
                pages.mapIndexed { i, page ->
                    ensureActive()
                    report(i.toFloat() / pages.size)
                    val known = if (fresh) null else library.reading(page, table)
                    known ?: run {
                        val e = engine ?: Engine(this, languageFiles(), prefs.now.language).also { engine = it }
                        val made = e.read(library.picture(page), table) { report((i + it) / pages.size) }
                        ensureActive()
                        library.keepReading(page, made, table)
                        made
                    }
                }.also { report(1f) }
            } finally {
                engine?.close()
            }
        }
    }

    /** Tesseract wants its data as ordinary files, so they are copied out of the app once. */
    private fun languageFiles(): File {
        val home = File(context.noBackupFilesDir, "reader-$DATA_VERSION")
        val dir = File(home, "tessdata").apply { mkdirs() }
        for (code in listOf("ben", "eng")) {
            val target = File(dir, "$code.traineddata")
            if (target.length() > 0) continue
            val part = File(dir, "$code.part")
            context.assets.open("tessdata/$code.traineddata").use { from -> part.outputStream().use { from.copyTo(it) } }
            check(part.renameTo(target)) { "The language files could not be unpacked" }
        }
        return home
    }

    private class Engine(private val scope: CoroutineScope, home: File, language: ReadLanguage) : AutoCloseable {
        private var report: (Float) -> Unit = {}

        private val api: TessBaseAPI = TessBaseAPI { p ->
            if (scope.isActive) report(p.percent / 100f) else stop()
        }

        init {
            if (!api.init(home.path, language.code, TessBaseAPI.OEM_LSTM_ONLY)) throw UserError("Text recognition could not start.")
            api.setVariable("user_defined_dpi", "300")
        }

        private fun stop() = api.stop()

        fun read(picture: File, table: Boolean, onProgress: (Float) -> Unit): Reading {
            report = onProgress
            var b = Images.loadOwn(picture, 3600)
            // Small print needs a certain height before it can be told apart.
            if (max(b.width, b.height) < 1500) b = android.graphics.Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
            val w = b.width
            val h = b.height
            val px = Images.pixels(b)
            b.recycle()
            val gray = Filters.evenGray(px, w, h)
            val grid = TableReader.findGrid(gray, w, h)
            val clean = if (grid == null) gray else {
                for (i in px.indices) px[i] = (0xFF shl 24) or (gray[i].toInt() and 255) * 0x010101
                TableReader.eraseGrid(px, w, h, grid)
                ByteArray(px.size) { px[it].toByte() }
            }
            api.setPageSegMode(if (grid != null || table) PageSegMode.PSM_SINGLE_BLOCK else PageSegMode.PSM_AUTO)
            api.setImage(clean, w, h, 1, w)
            // This call is the one that reports progress while it reads.
            api.getHOCRText(0)
            var words = words(w, h)
            val aspect = h.toFloat() / w
            if (grid != null && scope.isActive) {
                val page = PageText(words, aspect)
                val missed = TableReader.unreadCells(clean, w, h, page, grid).take(250)
                if (missed.isNotEmpty()) words = words + missed.mapNotNull { again(it, words, w, h) }
                words = words.sortedWith(compareBy({ it.line }, { it.left }))
            }
            api.clear()
            return Reading(PageText(words, aspect).mended(), grid)
        }

        private fun words(w: Int, h: Int): List<Word> {
            val it = api.resultIterator ?: return emptyList()
            val out = ArrayList<Word>()
            var line = -1
            var para = -1
            try {
                it.begin()
                do {
                    if (it.isAtBeginningOf(PageIteratorLevel.RIL_PARA)) para++
                    if (it.isAtBeginningOf(PageIteratorLevel.RIL_TEXTLINE)) line++
                    val text = it.getUTF8Text(PageIteratorLevel.RIL_WORD)?.trim()
                    if (text.isNullOrEmpty()) continue
                    val sure = it.confidence(PageIteratorLevel.RIL_WORD)
                    // Specks and creases come back as doubtful punctuation.
                    if (sure < 12f || (sure < 50f && text.none { c -> c.isLetterOrDigit() })) continue
                    val r = it.getBoundingBox(PageIteratorLevel.RIL_WORD) ?: continue
                    out += Word(text, r[0].toFloat() / w, r[1].toFloat() / h, r[2].toFloat() / w, r[3].toFloat() / h, max(0, line), max(0, para))
                } while (it.next(PageIteratorLevel.RIL_WORD))
            } finally {
                it.delete()
            }
            return out
        }

        /** Reads one cell by itself; lone digits are easily overlooked on a full page. */
        private fun again(cell: TableReader.Cell, words: List<Word>, w: Int, h: Int): Word? {
            api.setPageSegMode(PageSegMode.PSM_SINGLE_BLOCK)
            api.setRectangle(
                (cell.left * w).toInt(), (cell.top * h).toInt(),
                ((cell.right - cell.left) * w).toInt(), ((cell.bottom - cell.top) * h).toInt(),
            )
            val text = api.utF8Text?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
            if (text.none { it.isLetterOrDigit() }) return null
            val row = words.firstOrNull { it.centerY in cell.top..cell.bottom }
            val last = words.lastOrNull()
            return Word(text, cell.left, cell.top, cell.right, cell.bottom, row?.line ?: ((last?.line ?: 0) + 1), row?.para ?: (last?.para ?: 0))
        }

        override fun close() = api.recycle()
    }

    private companion object {
        /** Raise this when the language files in the app change. */
        const val DATA_VERSION = 1
    }
}
