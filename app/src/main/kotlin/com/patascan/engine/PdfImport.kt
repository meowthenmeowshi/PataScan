package com.patascan.engine

import android.content.Context
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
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
                val n = pdf.pageCount
                for (i in 0 until n) {
                    ensureActive()
                    step(i.toFloat() / n, "Page ${i + 1} of $n")
                    val picture = pdf.openPage(i).use { p ->
                        val k = min(300f / 72f, limit.toFloat() / max(p.width, p.height))
                        createBitmap(max(1, (p.width * k).roundToInt()), max(1, (p.height * k).roundToInt())).also { b ->
                            b.eraseColor(Color.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        }
                    }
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

    private fun open(file: File, password: String?): PdfRenderer {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            if (password != null && canUnlock) {
                return PdfRenderer(fd, LoadParams.Builder().setPassword(password).build())
            }
            return PdfRenderer(fd)
        } catch (e: SecurityException) {
            fd.close()
            throw LockedPdf(wrong = password != null)
        } catch (e: IOException) {
            fd.close()
            throw UserError("This file is not a PDF that can be opened. It may be damaged.", e)
        }
    }

    companion object {
        /** Android itself can open locked PDFs only since version 15. */
        val canUnlock: Boolean get() = Build.VERSION.SDK_INT >= 35
    }
}
