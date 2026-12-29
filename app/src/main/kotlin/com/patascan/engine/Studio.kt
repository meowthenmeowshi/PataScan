package com.patascan.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import com.patascan.core.imaging.Filters
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.ScanFilter
import com.patascan.core.imaging.Tuning
import com.patascan.data.Doc
import com.patascan.data.Draft
import com.patascan.data.Library
import com.patascan.data.Page
import com.patascan.data.Prefs
import com.patascan.data.ScanMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns photos into pages: finds the paper, flattens it, cleans it up and keeps the results. */
class Studio(
    private val context: Context,
    private val library: Library,
    private val prefs: Prefs,
    private val jobs: Jobs,
    private val scope: CoroutineScope,
) {
    private class Incoming(val pageId: String, val mode: ScanMode, val fromGallery: Boolean)

    private val queue = Channel<Incoming>(Channel.UNLIMITED)

    private val limit: Int get() = Images.pageLimit(context, prefs.now.fine)

    init {
        // Files that were on their way in when the app was closed.
        File(context.cacheDir, "incoming").deleteRecursively()
        scope.launch(Dispatchers.Default) {
            // Finish photos that were still waiting when the app was closed.
            library.ready().draft?.let { d ->
                d.pages.filterNot { it.ready }.forEach { queue.trySend(Incoming(it.id, d.mode, false)) }
            }
            for (next in queue) develop(next)
        }
    }

    // ---- the unsaved scan ------------------------------------------------------------------

    /**
     * Gets a draft ready for new photos. An unfinished scan of the same kind is carried on, unless
     * a [fresh] one is wanted. It is never thrown away: it is saved as a document first.
     */
    suspend fun openDraft(mode: ScanMode, into: String?, folder: String?, fresh: Boolean = false) {
        val old = library.ready().draft
        if (old != null && old.pages.isNotEmpty() && (fresh || old.mode != mode || old.into != into)) saveDraft()
        library.edit { s ->
            val d = s.draft
            if (d != null && d.pages.isNotEmpty()) s else s.copy(draft = Draft(mode, emptyList(), titleFor(mode), into, folder))
        }
    }

    suspend fun changeMode(mode: ScanMode) = library.edit { s ->
        s.copy(draft = s.draft?.copy(mode = mode, title = if (s.draft.pages.isEmpty()) titleFor(mode) else s.draft.title))
    }

    /** A photo file from the camera or the gallery. The file is moved into the library. Returns the page's id. */
    suspend fun addPhoto(photo: File, fromGallery: Boolean = false, replacing: String? = null): String {
        val mode = library.ready().draft?.mode ?: ScanMode.DOCUMENT
        val id = library.newPageId()
        withContext(Dispatchers.IO) {
            val raw = raw(id)
            if (!photo.renameTo(raw)) {
                photo.copyTo(raw, overwrite = true)
                photo.delete()
            }
        }
        val page = Page(id, filter = filterFor(mode), stamp = if (mode == ScanMode.TIMESTAMP) stampNow() else null)
        library.edit { s ->
            val d = s.draft ?: Draft(mode, emptyList(), titleFor(mode))
            val at = d.pages.indexOfFirst { it.id == replacing }
            val pages = if (at >= 0) d.pages.toMutableList().also { it[at] = page } else d.pages + page
            s.copy(draft = d.copy(pages = pages))
        }
        replacing?.let { library.dropFiles(listOf(it)) }
        queue.send(Incoming(id, mode, fromGallery))
        return id
    }

    private fun raw(pageId: String) = File(library.photo(pageId).parentFile, "raw.jpg")

    private suspend fun develop(next: Incoming) {
        val page = library.ready().page(next.pageId) ?: return
        try {
            val made = withContext(Dispatchers.Default) { develop(page, next) }
            library.edit { s ->
                val d = s.draft ?: return@edit s
                s.copy(draft = d.copy(pages = d.pages.flatMap { if (it.id == page.id) made else listOf(it) }))
            }
            // The page may have been deleted or the scan discarded in the meantime.
            library.dropFiles(made.map { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e("Studio", "Photo could not be used", e)
            library.edit { s -> s.copy(draft = s.draft?.let { d -> d.copy(pages = d.pages.filterNot { it.id == page.id }) }) }
            library.dropFiles(listOf(page.id))
            jobs.say(Jobs.explain(e))
        }
    }

    private suspend fun develop(page: Page, next: Incoming): List<Page> {
        val raw = raw(page.id)
        val photo = Images.load(raw, limit)
        keepOriginal(raw, photo, library.photo(page.id))

        val wantsEdges = prefs.now.findEdges && next.mode != ScanMode.TIMESTAMP && next.mode != ScanMode.ID_PHOTO
        val quad = if (wantsEdges) PageFinder.find(photo) else null
        // A picture from the gallery that shows no sheet of paper is most likely not a document photo.
        val filter = if (next.fromGallery && quad == null && next.mode == ScanMode.DOCUMENT) ScanFilter.ORIGINAL else page.filter

        if (next.mode == ScanMode.BOOK) {
            val spread = quad ?: Quad.full(1f, 1f)
            val cut = PageFinder.gutter(Images.straighten(Images.shrink(photo, 1000), spread, 1000))
            val (left, right) = spread.split(cut)
            val second = page.copy(id = library.newPageId())
            library.photo(page.id).copyTo(library.photo(second.id), overwrite = true)
            raw.delete()
            return listOf(finish(page.copy(quad = left, filter = filter), photo), finish(second.copy(quad = right, filter = filter), photo))
        }
        raw.delete()
        return listOf(finish(page.copy(quad = quad, filter = filter), photo))
    }

    /** Keeps the photo byte for byte when it is already an upright JPEG of a sensible size. */
    private fun keepOriginal(raw: File, photo: Bitmap, target: File) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(raw.path, o)
        val upright = o.outMimeType == "image/jpeg" && max(o.outWidth, o.outHeight) <= limit &&
            runCatching { ExifInterface(raw).let { it.rotationDegrees == 0 && !it.isFlipped } }.getOrDefault(false)
        if (upright) raw.copyTo(target, overwrite = true) else Images.saveJpeg(photo, target, PHOTO_QUALITY)
    }

    // ---- making and changing pages ---------------------------------------------------------

    /** The finished picture for the values of [page], at most [maxSide] long. */
    fun render(page: Page, photo: Bitmap, maxSide: Int): Bitmap {
        val flat = page.quad?.let { Images.straighten(photo, it, maxSide) } ?: Images.shrink(photo, maxSide)
        var b = Images.turn(flat, page.rotation)
        if (page.filter != ScanFilter.ORIGINAL || !page.tuning.isNeutral) {
            b = Images.repaint(if (b === photo) b.copy(Bitmap.Config.ARGB_8888, true) else b) { px, w, h ->
                Filters.apply(px, w, h, page.filter, page.tuning)
            }
        }
        page.stamp?.let { text ->
            if (b === photo || !b.isMutable) b = b.copy(Bitmap.Config.ARGB_8888, true)
            drawStamp(b, text)
        }
        return b
    }

    /** Writes the finished picture and its small version, and returns the page with its new size. */
    private fun finish(page: Page, photo: Bitmap): Page {
        val b = render(page, photo, limit)
        if (page.plain) library.finished(page.id).delete() else Images.saveJpeg(b, library.finished(page.id), PAGE_QUALITY)
        return sized(page, b)
    }

    private fun sized(page: Page, b: Bitmap): Page {
        Images.saveJpeg(Images.shrink(b, THUMB), library.thumb(page.id), 82)
        return page.copy(width = b.width, height = b.height, rev = page.rev + 1)
    }

    /** Applies new corners, turn, filter or tuning. Anything drawn on the page is replaced. */
    suspend fun remake(page: Page) = withContext(Dispatchers.Default) {
        val photo = Images.loadOwn(library.photo(page.id))
        val done = finish(page.copy(marked = false), photo)
        library.edit { s ->
            val next = s.withPage(page.id) { done }
            // The signature went with the marks.
            if (!page.marked) next else next.copy(docs = next.docs.map { d -> if (d.signed && d.pages.any { it.id == page.id } && d.pages.none { it.marked }) d.copy(signed = false) else d })
        }
        done
    }

    /** Turns the page a quarter to the right. The finished picture is turned as it is, which is quick and keeps what was drawn on it. */
    suspend fun turn(page: Page, degrees: Int = 90) = withContext(Dispatchers.Default) {
        val next = page.copy(rotation = (page.rotation + degrees + 360) % 360)
        // The date and time stay upright in their corner, so they have to be printed anew.
        if (page.stamp != null && !page.marked) return@withContext remake(next)
        val b = Images.turn(Images.loadOwn(library.picture(page)), degrees)
        if (next.plain) library.finished(page.id).delete() else Images.saveJpeg(b, library.finished(page.id), PAGE_QUALITY)
        val done = sized(next, b)
        library.edit { s -> s.withPage(page.id) { done } }
        done
    }

    /** Stores a page that was drawn on: signed, erased, or given a watermark. */
    suspend fun saveMarked(page: Page, picture: Bitmap, signed: Boolean = false) = withContext(Dispatchers.Default) {
        Images.saveJpeg(picture, library.finished(page.id), PAGE_QUALITY)
        val done = sized(page.copy(marked = true), picture)
        library.edit { s ->
            val next = s.withPage(page.id) { done }
            next.copy(docs = next.docs.map { d -> if (d.pages.any { it.id == page.id }) d.copy(signed = d.signed || signed, modified = System.currentTimeMillis()) else d })
        }
        done
    }

    /** Stores a picture that has no photo behind it, for example a sheet with both sides of a card. */
    suspend fun pageFrom(picture: Bitmap, quality: Int = PHOTO_QUALITY): Page = withContext(Dispatchers.Default) {
        val page = Page(library.newPageId())
        Images.saveJpeg(picture, library.photo(page.id), quality)
        sized(page, picture)
    }

    /** Waits until every photo of the draft has been worked on. */
    suspend fun settled(report: (Int, Int) -> Unit = { _, _ -> }): Draft? = library.shelf.first { s ->
        val pages = s?.draft?.pages.orEmpty()
        report(pages.count { it.ready }, pages.size)
        s != null && pages.all { it.ready }
    }?.draft

    /** Turns the draft into a document, or adds its pages to an existing one. Returns the document. */
    suspend fun saveDraft(): Doc? {
        val draft = settled() ?: return null
        if (draft.pages.isEmpty()) return null
        val pages = if (draft.mode == ScanMode.ID_CARD) listOf(cardSheet(draft.pages)) else draft.pages
        val target = library.ready().doc(draft.into)
        val doc = if (target != null) {
            library.changeDoc(target.id) { it.copy(pages = it.pages + pages) }
            library.ready().doc(target.id)
        } else {
            library.createDoc(draft.title, pages, draft.folder)
        }
        library.edit { it.copy(draft = null) }
        library.dropFiles(draft.pages.map { it.id })
        return doc
    }

    /** Both sides of a card on one A4 sheet, in real size or enlarged. */
    private suspend fun cardSheet(sides: List<Page>): Page = withContext(Dispatchers.Default) {
        val sheet = createBitmap(A4_W, A4_H)
        val canvas = Canvas(sheet).apply { drawColor(Color.WHITE) }
        val wide = prefs.now.wideCards
        val slots = sides.map { side ->
            val b = Images.loadOwn(library.picture(side), 2200)
            val shape = b.width.toFloat() / b.height
            // Bank and identity cards are 85.6 mm wide. Other shapes, such as a passport, are larger.
            val card = shape in 1.45f..1.75f || shape in 0.57f..0.69f
            val longMm = when {
                wide -> 150f
                card -> 85.6f
                else -> 125f
            }
            val long = longMm / 25.4f * 300f
            val k = min(long / max(b.width, b.height), A4_H * 0.42f / b.height)
            b to k
        }
        val gap = A4_H * 0.05f
        val total = slots.sumOf { (b, k) -> (b.height * k).toDouble() }.toFloat() + gap * (slots.size - 1)
        var y = (A4_H - total) / 2f
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for ((b, k) in slots) {
            val w = b.width * k
            val h = b.height * k
            val x = (A4_W - w) / 2f
            canvas.drawBitmap(Images.shrink(b, (max(w, h) * 1.4f).roundToInt()), null, RectF(x, y, x + w, y + h), paint)
            y += h + gap
        }
        pageFrom(sheet)
    }

    // ---- small helpers ---------------------------------------------------------------------

    /** Copies something picked in another app into a file of our own. */
    suspend fun fetch(uri: Uri): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "incoming").apply { mkdirs() }
        val file = File(dir, Library.newId())
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw UserError("This file could not be opened.")
            input.use { from -> file.outputStream().use { from.copyTo(it) } }
        } catch (e: SecurityException) {
            throw UserError("The other app did not allow PataScan to read this file.", e)
        }
        file
    }

    private fun filterFor(mode: ScanMode) = when (mode) {
        ScanMode.TIMESTAMP, ScanMode.ID_PHOTO, ScanMode.SLIDES -> ScanFilter.ORIGINAL
        ScanMode.ID_CARD -> ScanFilter.NO_SHADOW
        ScanMode.WHITEBOARD -> ScanFilter.MAGIC
        else -> prefs.now.filter
    }

    fun stampNow(): String {
        val now = Date()
        val date = SimpleDateFormat("HH:mm\nEEEE, d MMMM yyyy", Locale.ENGLISH).format(now)
        val note = prefs.now.stampNote.trim()
        return if (note.isEmpty()) date else "$date\n$note"
    }

    /** First line large, the rest below it, on a soft dark panel in the lower left corner. */
    fun drawStamp(b: Bitmap, text: String) {
        val lines = text.lines()
        val unit = min(b.width, b.height) / 100f
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = unit * 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val small = Paint(big).apply {
            textSize = unit * 3.6f
            typeface = Typeface.SANS_SERIF
        }
        // Shrink the lower lines when a long note would run off the picture.
        val room = b.width - unit * 14f
        val widest = lines.drop(1).maxOfOrNull { small.measureText(it) } ?: 0f
        if (widest > room) small.textSize *= room / widest
        val step = small.textSize * 1.4f
        val height = unit * 9f + step * (lines.size - 1) + unit * 5f
        val width = max(big.measureText(lines[0]), lines.drop(1).maxOfOrNull { small.measureText(it) } ?: 0f) + unit * 8f
        val left = unit * 3f
        val bottom = b.height - unit * 3f
        val canvas = Canvas(b)
        canvas.drawRoundRect(RectF(left, bottom - height, left + width, bottom), unit * 2f, unit * 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73000000 })
        var y = bottom - height + unit * 9.6f
        canvas.drawText(lines[0], left + unit * 3.4f, y, big)
        for (l in lines.drop(1)) {
            y += step
            canvas.drawText(l, left + unit * 4f, y, small)
        }
        canvas.drawRoundRect(
            RectF(left + unit * 1.6f, bottom - height + unit * 2.4f, left + unit * 2.2f, bottom - unit * 2.4f), unit, unit,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF52B599.toInt() },
        )
    }

    companion object {
        const val PHOTO_QUALITY = 91
        const val PAGE_QUALITY = 88
        const val THUMB = 560
        const val A4_W = 2480
        const val A4_H = 3508

        fun titleFor(mode: ScanMode): String {
            val name = when (mode) {
                ScanMode.DOCUMENT -> "PataScan"
                ScanMode.TEXT -> "Text"
                else -> mode.label
            }
            return "$name ${SimpleDateFormat("MM-dd-yyyy HH.mm", Locale.ENGLISH).format(Date())}"
        }
    }
}
