package com.patascan.data

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.patascan.core.imaging.Filters
import com.patascan.engine.Images
import com.patascan.engine.UserError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Signatures kept for the next time, as pictures without a background. */
class Signs(context: Context) {
    private val dir = File(context.filesDir, "signs")

    /** Newest first. */
    var files by mutableStateOf(list())
        private set

    private fun list() = dir.listFiles { f -> f.name.endsWith(".png") }.orEmpty().sortedByDescending { it.name }

    suspend fun add(picture: Bitmap): File {
        val file = File(dir, "${Library.newId()}.png")
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            file.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) { "The signature could not be saved" } }
        }
        files = list()
        return file
    }

    fun remove(file: File) {
        file.delete()
        files = list()
    }

    companion object {
        /** Lifts the ink of a signature off a photo of paper and leaves the rest see-through. */
        fun lift(photo: Bitmap): Bitmap {
            val b = Images.shrink(photo, 1400)
            val w = b.width
            val h = b.height
            val px = Images.pixels(b)
            val gray = Filters.evenGray(px, w, h)
            for (i in px.indices) {
                val ink = 255 - (gray[i].toInt() and 255)
                val a = ((ink - 50) * 255 / 110).coerceIn(0, 255)
                px[i] = (a shl 24) or if (a == 0) 0 else darker(px[i])
            }
            val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            return trim(out) ?: throw UserError("No signature was found in this picture. Write it with a dark pen on white paper.")
        }

        private fun darker(p: Int): Int {
            fun c(shift: Int) = ((p shr shift and 255) * 6 / 10)
            return (c(16) shl 16) or (c(8) shl 8) or c(0)
        }

        /** Cuts away the empty rims. Null when nothing is drawn. */
        fun trim(b: Bitmap): Bitmap? {
            val w = b.width
            val h = b.height
            val px = Images.pixels(b)
            val rows = IntArray(h)
            val cols = IntArray(w)
            for (y in 0 until h) for (x in 0 until w) if (px[y * w + x] ushr 24 > 60) {
                rows[y]++
                cols[x]++
            }
            // A single stray dot must not count as part of the signature.
            val need = 2
            val top = rows.indexOfFirst { it >= need }
            val left = cols.indexOfFirst { it >= need }
            if (top < 0 || left < 0) return null
            val bottom = rows.indexOfLast { it >= need }
            val right = cols.indexOfLast { it >= need }
            val pad = max(4, (right - left) / 60)
            val x0 = max(0, left - pad)
            val y0 = max(0, top - pad)
            val x1 = min(w - 1, right + pad)
            val y1 = min(h - 1, bottom + pad)
            if (x1 - x0 < 12 || y1 - y0 < 6) return null
            return Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
        }
    }
}
