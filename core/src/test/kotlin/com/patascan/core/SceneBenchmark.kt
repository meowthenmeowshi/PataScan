package com.patascan.core

import com.patascan.core.imaging.Frame
import com.patascan.core.imaging.Pt
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.QuadDetector
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.hypot

/**
 * Runs the page finder over a folder made by tools/make_scenes.py.
 * Skipped unless -Dpatascan.scenes=DIR is given.
 */
class SceneBenchmark {

    private class Result(val name: String, val live: Float, val still: Float, val score: Float, val ms: Float)

    @Test
    fun findsPagesInScenes() {
        val dir = System.getProperty("patascan.scenes")?.let(::File)
        assumeTrue("no scenes given", dir != null && File(dir, "corners.csv").exists())
        val outDir = System.getProperty("patascan.out")?.let { File(it).apply { mkdirs() } }

        val all = File(dir, "corners.csv").readLines().filter { it.isNotBlank() }
        val rows = all.filter { ',' in it }
        val falseAlarms = all.filter { ',' !in it }.map { name ->
            name to (QuadDetector.detect(frame(scale(ImageIO.read(File(dir, name)), 320)), minScore = 0f)?.score ?: 0f)
        }
        val results = rows.parallelStream().map { row ->
            val f = row.split(',')
            val n = f.drop(1).map { it.toFloat() }
            val truth = Quad(Pt(n[0], n[1]), Pt(n[2], n[3]), Pt(n[4], n[5]), Pt(n[6], n[7]))
            val img = ImageIO.read(File(dir, f[0]))
            val diag = hypot(img.width.toFloat(), img.height.toFloat())

            val small = scale(img, 320)
            val t = System.nanoTime()
            val live = QuadDetector.detect(frame(small))
            val ms = (System.nanoTime() - t) / 1e6f
            val liveErr = live?.quad?.scaled(img.width / small.width.toFloat(), img.height / small.height.toFloat())
                ?.let { error(it, truth) / diag } ?: Float.NaN

            val found = QuadDetector.detectNormalized(listOf(frame(small), frame(scale(img, 480))))
            var still: Quad? = null
            if (found != null) {
                val big = scale(img, 1280)
                still = QuadDetector.refine(found.quad.scaled(big.width.toFloat(), big.height.toFloat()), frame(big).luma, big.width, big.height, 9)
                    .scaled(img.width / big.width.toFloat(), img.height / big.height.toFloat())
            }
            val stillErr = still?.let { error(it, truth) / diag } ?: Float.NaN
            if (outDir != null && (stillErr.isNaN() || stillErr > 0.01f || liveErr.isNaN() || liveErr > 0.02f)) {
                draw(img, truth, still, File(outDir, f[0].replace(".png", ".jpg")))
            }
            Result(f[0], liveErr, stillErr, found?.score ?: 0f, ms)
        }.toList()

        val bad = results.filter { !(it.still <= 0.01f) || !(it.live <= 0.02f) }
        bad.sortedBy { it.name }.forEach {
            println("%-28s live %.4f  still %.4f  score %.2f".format(it.name, it.live, it.still, it.score))
        }
        println("empty tables: " + falseAlarms.joinToString { "%s %.2f".format(it.first.substringAfterLast('_').removeSuffix(".png"), it.second) })
        println("lowest scores with a page: " + results.map { it.score }.sorted().take(8).joinToString { "%.2f".format(it) })
        val okLive = results.count { it.live <= 0.02f }
        val okStill = results.count { it.still <= 0.01f }
        val good = results.filter { it.still <= 0.01f }.map { it.still }.sorted()
        println(
            "live ok %d/%d, still ok %d/%d, median still error %.4f of diagonal, median time %.1f ms".format(
                okLive, results.size, okStill, results.size, good.getOrElse(good.size / 2) { 0f },
                results.map { it.ms }.sorted()[results.size / 2],
            ),
        )
        assertTrue("page finder regressed", okStill >= results.size * 0.9)
    }

    /** Mean corner distance over the best of the four rotations. */
    private fun error(a: Quad, b: Quad): Float = (0..3).minOf { r ->
        (0..3).map { a.corners[(it + r) % 4].distanceTo(b.corners[it]) }.average().toFloat()
    }

    private fun frame(img: BufferedImage) =
        Frame.fromArgb(img.getRGB(0, 0, img.width, img.height, null, 0, img.width), img.width, img.height)

    private fun scale(img: BufferedImage, longSide: Int): BufferedImage {
        var cur = img
        while (maxOf(cur.width, cur.height) > longSide) {
            val k = maxOf(0.5, longSide.toDouble() / maxOf(cur.width, cur.height))
            val next = BufferedImage(maxOf(1, (cur.width * k).toInt()), maxOf(1, (cur.height * k).toInt()), BufferedImage.TYPE_INT_RGB)
            next.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                drawImage(cur, 0, 0, next.width, next.height, null)
                dispose()
            }
            cur = next
        }
        return cur
    }

    private fun draw(img: BufferedImage, truth: Quad, found: Quad?, file: File) {
        val o = BufferedImage(img.width / 3, img.height / 3, BufferedImage.TYPE_INT_RGB)
        o.createGraphics().apply {
            drawImage(img, 0, 0, o.width, o.height, null)
            stroke = BasicStroke(3f)
            for ((q, c) in listOf(truth to Color.GREEN, found to Color.RED)) {
                q ?: continue
                color = c
                val p = q.corners
                for (i in 0..3) drawLine((p[i].x / 3).toInt(), (p[i].y / 3).toInt(), (p[(i + 1) % 4].x / 3).toInt(), (p[(i + 1) % 4].y / 3).toInt())
            }
            dispose()
        }
        ImageIO.write(o, "jpg", file)
    }
}
