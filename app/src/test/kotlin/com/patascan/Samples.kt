package com.patascan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/** Pages and photos drawn on the spot, so the tests need no pictures of real documents. */
object Samples {

    /** Every test has folders of its own, but FileProvider remembers those of the first test that shared a file. */
    fun forgetFolders() {
        val seen = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
        seen.clear()
    }

    fun letter(title: String, lines: Int = 16, ink: Int = Color.rgb(35, 38, 45), w: Int = 1240, h: Int = 1754): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b).apply { drawColor(Color.WHITE) }
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 58f; typeface = Typeface.DEFAULT_BOLD; color = ink }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; color = ink }
        c.drawText(title, 110f, 190f, head)
        c.drawRect(110f, 225f, w - 110f, 229f, body)
        val words = "The meeting will be held in the conference room and every section must bring its monthly report with the list of pending work".split(" ")
        for (i in 0 until lines) {
            val line = StringBuilder()
            var k = i * 7
            while (body.measureText("$line ${words[k % words.size]}") < w - 230f) line.append(if (line.isEmpty()) "" else " ").append(words[k++ % words.size])
            c.drawText(if (i % 5 == 4) line.take(line.length / 2).toString() else line.toString(), 110f, 320f + i * 62f, body)
        }
        return b
    }

    fun table(w: Int = 1240, h: Int = 1754): Bitmap {
        val b = letter("Stock register", 3, w = w, h = h)
        val c = Canvas(b)
        val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 3f }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 32f }
        for (r in 0..8) for (col in 0..3) {
            val x = 110f + col * 255f
            val y = 540f + r * 90f
            c.drawRect(x, y, x + 255f, y + 90f, line)
            c.drawText(if (r == 0) listOf("Item", "Unit", "Rate", "Total")[col] else if (col == 0) "Part $r" else "${r * col * 12}", x + 18f, y + 58f, text)
        }
        return b
    }

    /** Where the corners of a sheet of A4 end up on a photo taken slightly from below and turned a little. */
    fun corners(w: Int = 1500, h: Int = 2000): FloatArray {
        val turn = Math.toRadians(5.0)
        val tilt = Math.toRadians(18.0)
        return listOf(-105.0 to -148.5, 105.0 to -148.5, 105.0 to 148.5, -105.0 to 148.5).flatMap { (x, y) ->
            val a = x * cos(turn) - y * sin(turn)
            val b = x * sin(turn) + y * cos(turn)
            val z = 430.0 - b * sin(tilt)
            listOf((w / 2 + 1.25 * w * a / z).toFloat(), (h / 2 + 1.25 * w * b * cos(tilt) / z).toFloat())
        }.toFloatArray()
    }

    /** A sheet of paper lying askew on a dark desk, as a phone sees it. */
    fun photo(paper: Bitmap, w: Int = 1500, h: Int = 2000): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b).apply { drawColor(Color.rgb(84, 62, 46)) }
        val m = Matrix().apply {
            setPolyToPoly(floatArrayOf(0f, 0f, paper.width.toFloat(), 0f, paper.width.toFloat(), paper.height.toFloat(), 0f, paper.height.toFloat()), 0, corners(w, h), 0, 4)
        }
        c.drawBitmap(paper, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return b
    }

    fun file(b: Bitmap, dir: File, name: String) = File(dir, name).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
}
