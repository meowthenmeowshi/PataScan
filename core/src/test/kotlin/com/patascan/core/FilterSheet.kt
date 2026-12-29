package com.patascan.core

import com.patascan.core.imaging.Filters
import com.patascan.core.imaging.InkColor
import com.patascan.core.imaging.PageShape
import com.patascan.core.imaging.Pt
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.ScanFilter
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Straightens a few scenes and writes every filter side by side. Skipped without -Dpatascan.scenes. */
class FilterSheet {

    @Test
    fun drawSheet() {
        val dir = System.getProperty("patascan.scenes")?.let(::File)
        val out = System.getProperty("patascan.out")?.let(::File)
        assumeTrue(dir != null && out != null && File(dir, "corners.csv").exists())
        out!!.mkdirs()
        val wanted = setOf("001", "002", "021", "037", "061")
        File(dir, "corners.csv").readLines().filter { it.substringBefore('_') in wanted }.forEach { row ->
            val f = row.split(',')
            val n = f.drop(1).map { it.toFloat() }
            val img = ImageIO.read(File(dir, f[0]))
            val q = Quad(Pt(n[0], n[1]), Pt(n[2], n[3]), Pt(n[4], n[5]), Pt(n[6], n[7]))
            val (w, h) = PageShape.outputSize(q, img.width, img.height, 1300)
            println("${f[0]} straightened to ${w}x$h ratio ${h.toFloat() / w}")
            val flat = TestImages.warp(img, q, w, h)
            val sheet = BufferedImage(w * 4, h * 2, BufferedImage.TYPE_INT_RGB)
            ScanFilter.entries.forEachIndexed { i, filter ->
                val px = flat.copyOf()
                val t = System.nanoTime()
                Filters.apply(px, w, h, filter)
                println("   %-12s %.0f ms".format(filter, (System.nanoTime() - t) / 1e6))
                sheet.setRGB(w * (i % 4), h * (i / 4), w, h, px, 0, w)
            }
            val px = flat.copyOf()
            Filters.apply(px, w, h, ScanFilter.MAGIC)
            Filters.fill(px, w, h, Filters.grow(Filters.inkMask(px, w, h, InkColor.BLUE, 0.5f), w, h, 3))
            sheet.setRGB(w * 3, h, w, h, px, 0, w)
            ImageIO.write(sheet, "png", File(out, f[0]))
        }
    }
}

object TestImages {
    /** Plain perspective straightening, good enough for tests. */
    fun warp(img: BufferedImage, q: Quad, w: Int, h: Int): IntArray {
        val src = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        val m = homography(w.toDouble(), h.toDouble(), q)
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val d = m[6] * x + m[7] * y + 1
            val sx = ((m[0] * x + m[1] * y + m[2]) / d).coerceIn(0.0, img.width - 2.0)
            val sy = ((m[3] * x + m[4] * y + m[5]) / d).coerceIn(0.0, img.height - 2.0)
            val ix = sx.toInt()
            val iy = sy.toInt()
            val fx = sx - ix
            val fy = sy - iy
            var p = 0xFF shl 24
            for (s in intArrayOf(16, 8, 0)) {
                fun c(a: Int, b: Int) = (src[(iy + b) * img.width + ix + a] shr s and 255).toDouble()
                val v = (c(0, 0) * (1 - fx) + c(1, 0) * fx) * (1 - fy) + (c(0, 1) * (1 - fx) + c(1, 1) * fx) * fy
                p = p or (v.toInt().coerceIn(0, 255) shl s)
            }
            out[y * w + x] = p
        }
        return out
    }

    private fun homography(w: Double, h: Double, q: Quad): DoubleArray {
        val from = listOf(0.0 to 0.0, w to 0.0, w to h, 0.0 to h)
        val a = Array(8) { DoubleArray(9) }
        q.corners.forEachIndexed { i, p ->
            val (x, y) = from[i]
            a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -p.x * x, -p.x * y, p.x.toDouble())
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -p.y * x, -p.y * y, p.y.toDouble())
        }
        for (c in 0..7) {
            val best = (c..7).maxByOrNull { kotlin.math.abs(a[it][c]) }!!
            val t = a[c]; a[c] = a[best]; a[best] = t
            for (r in 0..7) if (r != c) {
                val k = a[r][c] / a[c][c]
                for (j in c..8) a[r][j] -= k * a[c][j]
            }
        }
        return DoubleArray(8) { a[it][8] / a[it][it] }
    }
}
