package com.patascan.engine

import android.graphics.Bitmap
import com.patascan.core.imaging.Frame
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.QuadDetector

/** Looks for the sheet of paper in a still photo. */
object PageFinder {

    /** Corners 0..1, or null when no page stands out. */
    fun find(photo: Bitmap): Quad? {
        val large = Images.shrink(photo, 1280)
        val frames = listOf(320, 480).map { side ->
            val b = Images.shrink(large, side)
            Frame.fromArgb(Images.pixels(b), b.width, b.height)
        }
        val hit = QuadDetector.detectNormalized(frames) ?: return null
        val w = large.width
        val h = large.height
        val luma = Frame.fromArgb(Images.pixels(large), w, h).luma
        val sharp = QuadDetector.refine(hit.quad.scaled(w.toFloat(), h.toFloat()), luma, w, h, 9)
        val quad = sharp.clamped(w.toFloat(), h.toFloat()).scaled(1f / w, 1f / h).takeIf { it.isConvex() } ?: hit.quad
        // A hair inside the edge, so that no sliver of the desk is left along the rim of the page.
        return quad.inset(0.003f)
    }

    /** Where the two pages of an open book meet, 0..1 across the flattened spread. */
    fun gutter(spread: Bitmap): Float {
        val b = Images.shrink(spread, 640)
        val w = b.width
        val h = b.height
        val luma = Frame.fromArgb(Images.pixels(b), w, h).luma
        val column = FloatArray(w) { x ->
            var sum = 0f
            for (y in h / 12 until h - h / 12) sum += luma[y * w + x]
            sum / (h - h / 6)
        }
        val r = maxOf(1, w / 90)
        val soft = FloatArray(w) { x ->
            val a = maxOf(0, x - r)
            val z = minOf(w - 1, x + r)
            (a..z).map { column[it] }.average().toFloat()
        }
        val from = (w * 0.38f).toInt()
        val to = (w * 0.62f).toInt()
        val low = (from..to).minByOrNull { soft[it] } ?: return 0.5f
        val usual = soft.sliceArray(from..to).sorted().let { it[it.size / 2] }
        // The fold throws a soft shadow. Without one, cut in the middle.
        return if (usual - soft[low] > 7f) low.toFloat() / w else 0.5f
    }
}
