package com.patascan.camera

import androidx.camera.core.ImageProxy
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.patascan.core.imaging.Frame
import java.nio.ByteBuffer
import kotlin.math.max

private fun ByteBuffer.bytes(): ByteArray {
    rewind()
    return ByteArray(remaining()).also { get(it) }
}

/** A small, upright copy of a camera picture with brightness and colour, for finding the page. */
fun ImageProxy.toFrame(longSide: Int = 320): Frame {
    val turn = imageInfo.rotationDegrees
    val k = max(1, max(width, height) / longSide)
    val sw = width / k
    val sh = height / k
    val across = turn == 90 || turn == 270
    val w = if (across) sh else sw
    val h = if (across) sw else sh
    val luma = IntArray(w * h)
    val cb = IntArray(w * h)
    val cr = IntArray(w * h)

    val y = planes[0].buffer.bytes()
    val yRow = planes[0].rowStride
    val yStep = planes[0].pixelStride
    val u = planes[1].buffer.bytes()
    val v = planes[2].buffer.bytes()
    val cRow = planes[1].rowStride
    val cStep = planes[1].pixelStride

    for (sy in 0 until sh) for (sx in 0 until sw) {
        var sum = 0
        for (dy in 0 until k) for (dx in 0 until k) sum += y[(sy * k + dy) * yRow + (sx * k + dx) * yStep].toInt() and 255
        val out = when (turn) {
            90 -> sx * w + (sh - 1 - sy)
            180 -> (sh - 1 - sy) * w + (sw - 1 - sx)
            270 -> (sw - 1 - sx) * w + sy
            else -> sy * w + sx
        }
        luma[out] = sum / (k * k)
        // Colour comes at half the size of the brightness.
        val c = (sy * k / 2) * cRow + (sx * k / 2) * cStep
        cb[out] = u[c.coerceAtMost(u.size - 1)].toInt() and 255
        cr[out] = v[c.coerceAtMost(v.size - 1)].toInt() and 255
    }
    return Frame(w, h, luma, cb, cr)
}

/** Finds QR codes and barcodes, in camera pictures and in photos. */
class CodeFinder {
    private val reader = MultiFormatReader()

    fun look(image: ImageProxy): Result? {
        val w = image.width
        val h = image.height
        val row = image.planes[0].rowStride
        val data = image.planes[0].buffer.bytes()
        // Barcodes are read along the rows of the picture, so it is tried turned by a quarter as well.
        val turned = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) turned[x * h + (h - 1 - y)] = data[y * row + x]
        return read(HybridBinarizer(PlanarYUVLuminanceSource(data, row, h, 0, 0, w, h, false)))
            ?: read(HybridBinarizer(PlanarYUVLuminanceSource(turned, h, w, 0, 0, h, w, false)))
    }

    /** Takes its time: also finds codes that are light on dark, or printed badly. */
    fun look(px: IntArray, w: Int, h: Int): Result? {
        val turned = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) turned[x * h + (h - 1 - y)] = px[y * w + x]
        val straight = RGBLuminanceSource(w, h, px)
        for (source in listOf(straight, straight.invert(), RGBLuminanceSource(h, w, turned))) {
            read(HybridBinarizer(source), careful = true)?.let { return it }
            read(GlobalHistogramBinarizer(source), careful = true)?.let { return it }
        }
        return null
    }

    private fun read(picture: Binarizer, careful: Boolean = false): Result? = try {
        reader.decode(BinaryBitmap(picture), if (careful) mapOf(DecodeHintType.TRY_HARDER to true) else null)
    } catch (e: ReaderException) {
        null
    } catch (e: IndexOutOfBoundsException) {
        // A damaged code can lead the reader astray.
        null
    } finally {
        reader.reset()
    }
}
