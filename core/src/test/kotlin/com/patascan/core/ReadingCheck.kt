package com.patascan.core

import com.patascan.core.export.SheetData
import com.patascan.core.export.SheetWriter
import com.patascan.core.export.WordPage
import com.patascan.core.export.WordWriter
import com.patascan.core.imaging.Filters
import com.patascan.core.text.PageText
import com.patascan.core.text.TableReader
import com.patascan.core.text.Word
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Reads page images with the desktop tesseract program and the same steps the app uses, then
 * writes the Word and Excel files. Skipped unless -Dpatascan.scenes=DIR_WITH_PNGS is given.
 */
class ReadingCheck {
    @Test
    fun readPages() {
        val dir = System.getProperty("patascan.scenes")?.let(::File)
        val out = System.getProperty("patascan.out")?.let(::File)
        assumeTrue(dir != null && out != null && !File(dir, "corners.csv").exists())
        out!!.mkdirs()
        for (f in dir!!.listFiles { x -> x.extension == "png" }!!.sorted()) {
            val img = ImageIO.read(f)
            val w = img.width
            val h = img.height
            val gray = Filters.evenGray(img.getRGB(0, 0, w, h, null, 0, w), w, h)
            val grid = TableReader.findGrid(gray, w, h)
            println("${f.name}: grid ${grid?.columns?.size} x ${grid?.rows?.size}")
            val px = IntArray(w * h) { (0xFF shl 24) or (gray[it].toInt() and 255) * 0x010101 }
            grid?.let { TableReader.eraseGrid(px, w, h, it) }
            val clean = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, w, h, px, 0, w) }
            val tmp = File(out, f.nameWithoutExtension + "_clean.png").also { ImageIO.write(clean, "png", it) }
            val tsv = ProcessBuilder("tesseract", tmp.path, "-", "-l", "ben+eng", "--psm", "6", "tsv")
                .redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment()["OMP_THREAD_LIMIT"] = "1" }.start().inputStream.bufferedReader().readLines().drop(1)
            val lineIds = LinkedHashMap<String, Int>()
            val paraIds = LinkedHashMap<String, Int>()
            val words = tsv.map { it.split('\t') }.filter { it.size == 12 && it[0] == "5" && it[11].isNotBlank() }.map { c ->
                Word(
                    c[11], c[6].toFloat() / w, c[7].toFloat() / h, (c[6].toFloat() + c[8].toFloat()) / w, (c[7].toFloat() + c[9].toFloat()) / h,
                    lineIds.getOrPut("${c[2]}.${c[3]}.${c[4]}") { lineIds.size }, paraIds.getOrPut("${c[2]}.${c[3]}") { paraIds.size },
                )
            }
            val page = PageText(words, h.toFloat() / w).mended()
            val rows = TableReader.read(page, grid)
            println("   unread cells: ${grid?.let { TableReader.unreadCells(gray, w, h, page, it).size }}")
            rows.forEach { println("   $it") }
            File(out, f.nameWithoutExtension + ".xlsx").outputStream().use { SheetWriter.write(it, f.name, listOf(SheetData("Page 1", rows, grid != null))) }
            File(out, f.nameWithoutExtension + ".docx").outputStream().use { WordWriter.write(it, f.name, listOf(WordPage(TableReader.parts(page, grid)))) }
        }
    }
}
