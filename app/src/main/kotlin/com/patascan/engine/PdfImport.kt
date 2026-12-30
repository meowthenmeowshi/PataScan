package com.patascan.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresExtension
import androidx.core.graphics.createBitmap
import com.patascan.data.Library
import com.patascan.data.Page
import com.patascan.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The PDF asks for a password. [wrong] is set when the one given did not fit. */
class LockedPdf(val wrong: Boolean) : Exception("This PDF is locked with a password")

/** Turns the pages of a PDF into pages of a document. */
class PdfImport(private val context: Context, private val library: Library, private val studio: Studio, private val prefs: Prefs) {

    suspend fun pages(file: File, password: String?, step: (Float, String) -> Unit): List<Page> = withContext(Dispatchers.IO) {
        val limit = Images.pageLimit(context, prefs.now.fine)
        val made = ArrayList<Page>()
        try {
            open(file, password).use { pdf ->
                for (i in 0 until pdf.count) {
                    ensureActive()
                    step(i.toFloat() / pdf.count, "Page ${i + 1} of ${pdf.count}")
                    val picture = pdf.picture(i, limit)
                    made += studio.pageFrom(picture, quality = 85)
                    picture.recycle()
                }
            }
            made
        } catch (e: Throwable) {
            library.dropFiles(made.map { it.id })
            throw e
        }
    }

    private fun open(file: File, password: String?): OpenPdf {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            return when {
                password == null || !canUnlock -> SystemPdf(PdfRenderer(fd))
                Build.VERSION.SDK_INT >= 35 -> SystemPdf(PdfRenderer(fd, LoadParams.Builder().setPassword(password).build()))
                else -> updatedPdf(fd, password)
            }
        } catch (e: SecurityException) {
            fd.close()
            throw LockedPdf(wrong = password != null)
        } catch (e: IOException) {
            fd.close()
            throw UserError("This file is not a PDF that can be opened. It may be damaged.", e)
        }
    }

    /** Android has two readers for PDF files that do the same but share no type. */
    private abstract class OpenPdf : AutoCloseable {
        abstract val count: Int
        abstract fun picture(page: Int, limit: Int): Bitmap

        /** White paper of 300 dots per inch, or smaller where the page would grow past [limit]. */
        protected fun paper(w: Int, h: Int, limit: Int): Bitmap {
            val k = min(300f / 72f, limit.toFloat() / max(w, h))
            return createBitmap(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt())).also { it.eraseColor(Color.WHITE) }
        }
    }

    private class SystemPdf(private val pdf: PdfRenderer) : OpenPdf() {
        override val count = pdf.pageCount
        override fun picture(page: Int, limit: Int) = pdf.openPage(page).use { p ->
            paper(p.width, p.height, limit).also { p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
        }
        override fun close() = pdf.close()
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
    private class UpdatedPdf(private val pdf: PdfRendererPreV) : OpenPdf() {
        override val count = pdf.pageCount
        override fun picture(page: Int, limit: Int) = pdf.openPage(page).use { p ->
            paper(p.width, p.height, limit).also { p.render(it, null, null, RenderParams.Builder(RenderParams.RENDER_MODE_FOR_PRINT).build()) }
        }
        override fun close() = pdf.close()
    }

    companion object {
        /** Android can open locked PDFs since version 15, and from version 12 on once its system updates are recent enough. */
        val canUnlock: Boolean get() = Build.VERSION.SDK_INT >= 35 || canUnlockByUpdate

        private val canUnlockByUpdate get() = Build.VERSION.SDK_INT >= 31 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13

        @SuppressLint("NewApi") // Only reached when canUnlockByUpdate holds.
        private fun updatedPdf(fd: ParcelFileDescriptor, password: String): OpenPdf =
            UpdatedPdf(PdfRendererPreV(fd, LoadParams.Builder().setPassword(password).build()))
    }
}
