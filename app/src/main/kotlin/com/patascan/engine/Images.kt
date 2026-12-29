package com.patascan.engine

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import com.patascan.core.imaging.PageShape
import com.patascan.core.imaging.Quad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Loading, turning, straightening and saving pictures. */
object Images {

    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    /** Long side of a stored page: A4 at 300 dots per inch, or a little more on request. */
    fun pageLimit(context: Context, fine: Boolean): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return when {
            am.isLowRamDevice || am.largeMemoryClass < 200 -> 2400
            fine && am.largeMemoryClass >= 400 -> 4200
            else -> 3508
        }
    }

    fun sizeOf(file: File): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0) throw UserError("This picture could not be opened.")
        return o.outWidth to o.outHeight
    }

    /** Opens any picture the phone understands, turned upright, no larger than [maxSide]. */
    fun load(file: File, maxSide: Int): Bitmap = try {
        if (Build.VERSION.SDK_INT >= 28) decodeModern(file, maxSide) else decodeOld(file, maxSide)
    } catch (e: OutOfMemoryError) {
        throw e
    } catch (e: Exception) {
        throw UserError("This picture could not be opened.", e)
    }

    @androidx.annotation.RequiresApi(28)
    private fun decodeModern(file: File, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            decoder.setOnPartialImageListener { true }
            val k = maxSide.toFloat() / max(info.size.width, info.size.height)
            if (k < 1f) {
                decoder.setTargetSize(max(1, (info.size.width * k).roundToInt()), max(1, (info.size.height * k).roundToInt()))
            }
        }

    private fun decodeOld(file: File, maxSide: Int): Bitmap {
        val raw = loadOwn(file, maxSide)
        val exif = ExifInterface(file)
        val flipped = exif.isFlipped
        val degrees = exif.rotationDegrees
        if (!flipped && degrees == 0) return raw
        val m = Matrix().apply {
            if (flipped) postScale(-1f, 1f)
            postRotate(degrees.toFloat())
        }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }

    /** Opens one of the app's own JPEGs, which are always upright. */
    fun loadOwn(file: File, maxSide: Int = Int.MAX_VALUE): Bitmap {
        val (w, h) = sizeOf(file)
        val long = max(w, h)
        val o = BitmapFactory.Options().apply {
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            while (long / (inSampleSize * 2) >= maxSide * 0.9f) inSampleSize *= 2
        }
        val b = BitmapFactory.decodeFile(file.path, o) ?: throw UserError("This picture could not be opened.")
        return if (max(b.width, b.height) > maxSide) shrink(b, maxSide) else b
    }

    /** Scales down in halves, so that thin lines fade evenly instead of breaking up. */
    fun shrink(b: Bitmap, longSide: Int): Bitmap {
        var now = b
        while (max(now.width, now.height) >= longSide * 2) {
            now = now.scale(max(1, now.width / 2), max(1, now.height / 2))
        }
        val long = max(now.width, now.height)
        if (long <= longSide) return now
        val k = longSide.toFloat() / long
        return now.scale(max(1, (now.width * k).roundToInt()), max(1, (now.height * k).roundToInt()))
    }

    /** Cuts the paper out of a photo and makes it flat. [quad] runs 0..1. */
    fun straighten(photo: Bitmap, quad: Quad, maxSide: Int): Bitmap {
        val q = quad.scaled(photo.width.toFloat(), photo.height.toFloat())
        val (w, h) = PageShape.outputSize(q, photo.width, photo.height, maxSide)
        val out = createBitmap(max(8, w), max(8, h))
        val m = Matrix()
        val from = q.corners.flatMap { listOf(it.x, it.y) }.toFloatArray()
        val ow = out.width.toFloat()
        val oh = out.height.toFloat()
        m.setPolyToPoly(from, 0, floatArrayOf(0f, 0f, ow, 0f, ow, oh, 0f, oh), 0, 4)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(photo, m, smooth)
        }
        return out
    }

    fun turn(b: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return b
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(d.toFloat()) }, true)
    }

    /** Runs [change] on the raw pixels and puts the result back. */
    inline fun repaint(b: Bitmap, change: (px: IntArray, w: Int, h: Int) -> Unit): Bitmap {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        change(px, w, h)
        val out = if (b.isMutable && b.config == Bitmap.Config.ARGB_8888) b else createBitmap(w, h)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** Writes next to the target first, so a full disk never leaves a broken page behind. */
    fun saveJpeg(b: Bitmap, file: File, quality: Int) {
        file.parentFile?.mkdirs()
        val part = File(file.parentFile, file.name + ".part")
        try {
            FileOutputStream(part).use { out ->
                check(b.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "The picture could not be saved" }
                out.fd.sync()
            }
            check(part.renameTo(file)) { "The picture could not be saved" }
        } finally {
            part.delete()
        }
    }

    // ---- pictures for the screen -----------------------------------------------------------

    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6).coerceAtMost(96L shl 20).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    private fun key(file: File, rev: Int, maxSide: Int) = "${file.path}@$rev@$maxSide"

    fun cached(file: File, rev: Int, maxSide: Int): ImageBitmap? = cache.get(key(file, rev, maxSide))

    /** Null when the picture is missing or broken. */
    suspend fun forScreen(file: File, rev: Int, maxSide: Int): ImageBitmap? = cached(file, rev, maxSide) ?: withContext(Dispatchers.IO) {
        runCatching { loadOwn(file, maxSide).also { it.prepareToDraw() }.asImageBitmap() }.getOrNull()
            ?.also { cache.put(key(file, rev, maxSide), it) }
    }

    fun forget(pageIds: Collection<String>) {
        for (k in cache.snapshot().keys) if (pageIds.any { k.contains("/$it/") }) cache.remove(k)
    }
}

/** A problem described in words meant for the person using the app. */
class UserError(message: String, cause: Throwable? = null) : Exception(message, cause)
