package com.patascan.core

import com.patascan.core.export.TableBlock
import com.patascan.core.export.TextBlock
import com.patascan.core.imaging.Filters
import com.patascan.core.imaging.Frame
import com.patascan.core.imaging.InkColor
import com.patascan.core.imaging.PageShape
import com.patascan.core.imaging.Holding
import com.patascan.core.imaging.Pt
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.QuadDetector
import com.patascan.core.imaging.QuadTracker
import com.patascan.core.imaging.ScanFilter
import com.patascan.core.imaging.Tuning
import com.patascan.core.text.PageText
import com.patascan.core.text.TableReader
import com.patascan.core.text.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.lang.management.ManagementFactory
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** Quick checks of the scan engine on drawn pictures. */
class ScanEngineTest {

    private fun picture(w: Int, h: Int, background: Color, draw: (Graphics2D) -> Unit): IntArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = background
        g.fillRect(0, 0, w, h)
        draw(g)
        g.dispose()
        return img.getRGB(0, 0, w, h, null, 0, w)
    }

    private fun speckle(px: IntArray, amount: Int) {
        val rnd = Random(5)
        for (i in px.indices) {
            val d = rnd.nextInt(-amount, amount + 1)
            fun c(s: Int) = (((px[i] ushr s) and 255) + d).coerceIn(0, 255) shl s
            px[i] = (0xFF shl 24) or c(16) or c(8) or c(0)
        }
    }

    @Test
    fun findsPageAndLeavesEmptyTableAlone() {
        val truth = Quad(Pt(52f, 40f), Pt(196f, 58f), Pt(184f, 268f), Pt(38f, 250f))
        val px = picture(240, 320, Color(96, 74, 58)) { g ->
            g.color = Color(238, 236, 230)
            g.fill(Polygon(truth.corners.map { it.x.toInt() }.toIntArray(), truth.corners.map { it.y.toInt() }.toIntArray(), 4))
            g.color = Color(70, 70, 74)
            g.stroke = BasicStroke(2f)
            for (i in 0 until 12) g.drawLine(66, 78 + i * 14, 166 - (i % 3) * 20, 90 + i * 14)
        }
        speckle(px, 6)
        val found = QuadDetector.detect(Frame.fromArgb(px, 240, 320))
        assertNotNull(found)
        val worst = found!!.quad.corners.zip(truth.corners).maxOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }
        assertTrue("corner off by $worst", worst < 5f)

        val table = picture(240, 320, Color(96, 74, 58)) {}
        speckle(table, 6)
        assertNull(QuadDetector.detect(Frame.fromArgb(table, 240, 320)))
    }

    @Test
    fun straightensToTheTruePaperShape() {
        // An A4 page seen straight on, and one seen from a low angle by a camera of 3000 x 4000.
        val flat = PageShape.outputSize(Quad(Pt(400f, 500f), Pt(2500f, 500f), Pt(2500f, 3470f), Pt(400f, 3470f)), 3000, 4000, 3508)
        assertEquals(1.414f, flat.second.toFloat() / flat.first, 0.02f)
        assertTrue(flat.second <= 3508)
        val whole = PageShape.outputSize(Quad.full(1200f, 800f), 1200, 800, 3508)
        assertEquals(1.5f, whole.first.toFloat() / whole.second, 0.02f)
    }

    @Test
    fun turnsAnOutlineWithItsPicture() {
        val q = Quad(Pt(0.1f, 0.2f), Pt(0.8f, 0.25f), Pt(0.85f, 0.9f), Pt(0.15f, 0.7f))
        val r = q.turned(1)
        // Turned to the right, the old bottom-left corner becomes the top-left one.
        assertEquals(1f - 0.7f, r.tl.x, 1e-5f)
        assertEquals(0.15f, r.tl.y, 1e-5f)
        assertTrue(r.isConvex() && r.tl.x < r.tr.x && r.tl.y < r.bl.y)
        assertEquals(q.br.x, q.turned(1).turned(3).br.x, 1e-5f)
        assertEquals(q.tl.y, q.turned(2).turned(2).tl.y, 1e-5f)
    }

    @Test
    fun outlineTrackerWaitsForAStillPage() {
        val page = Quad(Pt(0.2f, 0.15f), Pt(0.8f, 0.15f), Pt(0.8f, 0.85f), Pt(0.2f, 0.85f))
        val t = QuadTracker()
        var now = 0L
        fun see(q: Quad?): QuadTracker.View {
            now += 60
            return t.update(q, now)
        }
        // A single stray detection is not shown at once.
        assertNull(see(page).quad)
        assertNotNull(see(page).quad)
        // A moving page never counts as still.
        for (i in 0 until 20) assertTrue(!see(page.map { Pt(it.x + i * 0.006f, it.y) }).still)
        var still = false
        for (i in 0 until 20) still = see(page.map { Pt(it.x + 0.12f, it.y) }).still || still
        assertTrue(still)
        // The same page is not taken twice, but the next one is.
        t.captured()
        for (i in 0 until 30) assertTrue(!see(page.map { Pt(it.x + 0.12f, it.y) }).still)
        for (i in 0 until 12) see(null)
        assertNull(see(null).quad)
        still = false
        for (i in 0 until 30) still = see(page).still || still
        assertTrue(still)
    }

    @Test
    fun outlineTrackerWorksOnASlowPhone() {
        val page = Quad(Pt(0.2f, 0.15f), Pt(0.8f, 0.15f), Pt(0.8f, 0.85f), Pt(0.2f, 0.85f))
        val t = QuadTracker()
        var now = 0L
        fun see(q: Quad?): QuadTracker.View {
            now += 2100
            return t.update(q, now)
        }
        // One look every two seconds: a page that moves is not taken, one that stays is.
        for (i in 0 until 8) assertTrue(!see(page.map { Pt(it.x + i * 0.03f, it.y) }).still)
        assertTrue((0 until 4).any { see(page).still })
        t.captured()
        for (i in 0 until 6) assertTrue(!see(page).still)
        see(null)
        assertTrue((0 until 4).any { see(page).still })
    }

    @Test
    fun aJerkOfTheHandDoesNotTurnThePage() {
        val h = Holding()
        var now = 1000L
        fun hold(x: Float, y: Float, z: Float, ms: Long): Holding.Way {
            val end = now + ms
            while (now < end) {
                now += 60
                h.feel(x, y, z, now)
            }
            return h.way
        }
        assertEquals(Holding.Way.UPRIGHT, hold(0f, 9f, 4f, 1000))
        // Above a desk, looking down: moved quickly to the side, shaken, and tilted a little.
        assertEquals(Holding.Way.UPRIGHT, hold(0f, 1f, 9.7f, 1000))
        assertEquals(Holding.Way.UPRIGHT, hold(8f, 1f, 9.7f, 300))
        assertEquals(Holding.Way.UPRIGHT, hold(-8f, 1f, 9.7f, 300))
        assertEquals(Holding.Way.UPRIGHT, hold(4f, 0f, 9f, 3000))
        // Really held on its side, then pointed down: it stays that way.
        assertEquals(Holding.Way.RIGHT_SIDE_UP, hold(9f, 0.5f, 3f, 1500))
        assertEquals(Holding.Way.RIGHT_SIDE_UP, hold(1f, 0f, 9.7f, 2000))
        assertEquals(Holding.Way.LEFT_SIDE_UP, hold(-7f, 1f, 6f, 1500))
        assertEquals(Holding.Way.UPRIGHT, hold(0f, 7f, 7f, 1500))
    }

    @Test
    fun splitsABookInPerspective() {
        val q = Quad(Pt(0f, 0f), Pt(10f, 2f), Pt(10f, 8f), Pt(0f, 10f))
        assertEquals(q.tl, q.at(0f, 0f))
        assertEquals(q.br.x, q.at(1f, 1f).x, 1e-3f)
        // The far half of the page looks shorter, so its middle sits beyond the middle of the photo.
        assertTrue(q.at(0.5f, 0.5f).x > 5.5f)
        val (left, right) = q.split(0.5f)
        assertEquals(left.tr, right.tl)
        assertEquals(left.br, right.bl)
        assertTrue(left.isConvex() && right.isConvex())
    }

    @Test
    fun filtersClearShadowsAndKeepWriting() {
        val w = 600
        val h = 800
        val page = picture(w, h, Color.WHITE) { g ->
            g.color = Color(30, 30, 34)
            for (r in 0 until 14) for (c in 0 until 20) g.fillRect(60 + c * 24, 70 + r * 48, 14, 5)
        }
        // A shadow that darkens the page from left to right.
        for (y in 0 until h) for (x in 0 until w) {
            val k = 0.92f - 0.5f * x / w
            val v = ((page[y * w + x] and 255) * k).toInt()
            page[y * w + x] = (0xFF shl 24) or (v * 0x010101)
        }
        for (filter in ScanFilter.entries) {
            val out = page.copyOf()
            Filters.apply(out, w, h, filter, Tuning())
            val ink = out[(70 + 2) * w + 60 + 7] and 255
            val farInk = out[(70 + 13 * 48 + 2) * w + 60 + 19 * 24 + 7] and 255
            if (filter in listOf(ScanFilter.MAGIC, ScanFilter.NO_SHADOW, ScanFilter.BLACK_WHITE, ScanFilter.GRAY, ScanFilter.SAVE_INK)) {
                val left = out[40 * w + 30] and 255
                val right = out[40 * w + w - 30] and 255
                assertTrue("$filter paper $left / $right", left > 225 && right > 225)
                assertTrue("$filter paper differs", abs(left - right) < 20)
            }
            assertTrue("$filter ink $ink / $farInk", ink < 190 && farInk < 190)
        }
    }

    @Test
    fun removesColouredInkOnly() {
        val w = 500
        val h = 300
        val px = picture(w, h, Color(250, 250, 248)) { g ->
            g.color = Color(28, 28, 30)
            for (i in 0 until 10) g.fillRect(40 + i * 40, 60, 22, 6)
            g.color = Color(200, 34, 40)
            g.stroke = BasicStroke(5f)
            g.drawLine(60, 200, 420, 180)
        }
        val mask = Filters.inkMask(px, w, h, InkColor.RED, 0.5f)
        Filters.fill(px, w, h, Filters.grow(mask, w, h, 3))
        assertTrue("red line is gone", (px[190 * w + 240] shr 8 and 255) > 225)
        assertTrue("black text stays", (px[62 * w + 50] and 255) < 60)
    }

    /** Marks all over a page in print quality must not need more memory than a small phone gives to an app. */
    @Test
    fun wholePagesFitIntoMemory() {
        val w = 2480
        val h = 3508
        val paper = Color(244, 243, 240).rgb
        val blue = Color(30, 62, 180).rgb
        val px = IntArray(w * h) { paper }
        for (line in 0 until 6) {
            val top = 120 + line * (h - 300) / 5
            for (y in top until top + 14) for (x in 150 until w - 150) px[y * w + x] = blue
        }
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        fun megabytes(work: () -> Unit): Long {
            val before = threads.getThreadAllocatedBytes(Thread.currentThread().id)
            work()
            return (threads.getThreadAllocatedBytes(Thread.currentThread().id) - before) shr 20
        }
        lateinit var mask: BooleanArray
        val finding = megabytes { mask = Filters.grow(Filters.inkMask(px, w, h, InkColor.BLUE, 0.5f), w, h, 4) }
        val filling = megabytes { Filters.fill(px, w, h, mask) }
        assertTrue("finding the ink takes $finding MB", finding < 170)
        assertTrue("filling takes $filling MB", filling < 60)
        for (y in 0 until h step 7) for (x in 0 until w step 7) {
            val p = px[y * w + x]
            assertTrue("$x, $y: ${p and 0xFFFFFF}", abs((p shr 16 and 255) - 244) < 4 && abs((p and 255) - 240) < 4)
        }
    }

    private val rowsOf = listOf(listOf("No", "Name", "Total"), listOf("1", "Pipe", "120"), listOf("2", "Valve", "1,500"))

    @Test
    fun readsRuledTable() {
        val w = 900
        val h = 1200
        val px = picture(w, h, Color.WHITE) { g ->
            g.color = Color.BLACK
            g.stroke = BasicStroke(3f)
            for (r in 0..3) g.drawLine(100, 300 + r * 100, 800, 300 + r * 100)
            for (x in listOf(100, 200, 550, 800)) g.drawLine(x, 300, x, 600)
        }
        val gray = ByteArray(w * h) { (px[it] and 255).toByte() }
        val grid = TableReader.findGrid(gray, w, h)
        assertNotNull(grid)
        assertEquals(4, grid!!.columns.size)
        assertEquals(4, grid.rows.size)
        val at = listOf(120f, 230f, 600f)
        val words = ArrayList<Word>()
        words += Word("Budget", 0.3f, 0.10f, 0.6f, 0.12f, 0, 0)
        rowsOf.forEachIndexed { r, row ->
            row.forEachIndexed { c, t ->
                words += Word(t, at[c] / w, (330f + r * 100) / h, (at[c] + 60) / w, (360f + r * 100) / h, r + 1, 1)
            }
        }
        val page = PageText(words, h.toFloat() / w)
        assertEquals(listOf(listOf("Budget")) + rowsOf, TableReader.read(page, grid))
        val parts = TableReader.parts(page, grid)
        assertEquals("Budget", (parts[0] as TextBlock).text)
        assertEquals(rowsOf, (parts[1] as TableBlock).rows)
        assertEquals(0, TableReader.unreadCells(gray, w, h, page, grid).size)

        TableReader.eraseGrid(px, w, h, grid)
        assertTrue("lines are wiped", px.none { it and 255 < 128 })
    }

    @Test
    fun readsTableWithoutLines() {
        val words = ArrayList<Word>()
        val at = listOf(0.1f, 0.3f, 0.7f)
        rowsOf.forEachIndexed { r, row ->
            row.forEachIndexed { c, t -> words += Word(t, at[c], 0.2f + r * 0.05f, at[c] + 0.1f, 0.22f + r * 0.05f, r, 0) }
        }
        assertEquals(rowsOf, TableReader.read(PageText(words, 1.414f), null))
    }

    @Test
    fun wipingThroughTextLeavesCleanPaper() {
        for (dark in listOf(false, true)) {
            val w = 400
            val h = 200
            val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            // Paper with a soft shadow across it, and the same with light and dark swapped, like a blackboard.
            for (x in 0 until w) for (y in 0 until h) (if (dark) 40 + x / 20 else 235 - x / 10).let { img.setRGB(x, y, Color(it, it, it).rgb) }
            g.color = if (dark) Color.WHITE else Color.BLACK
            for (r in 0 until 5) for (c in 0 until 24) g.fillRect(12 + c * 16, 20 + r * 36, 10, 14)
            val px = img.getRGB(0, 0, w, h, null, 0, w)
            // The wipe takes one line whole and cuts the lines above and below it in half.
            val mask = BooleanArray(w * h) { it / w in 63..137 && it % w in 40..360 }
            Filters.fill(px, w, h, mask)
            for (i in px.indices) if (mask[i]) {
                val want = if (dark) 40 + i % w / 20 else 235 - i % w / 10
                assertTrue("At ${i % w}, ${i / w}: ${px[i] and 255} instead of $want", abs((px[i] and 255) - want) < 14)
            }
        }
    }
}
