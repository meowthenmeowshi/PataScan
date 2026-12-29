package com.patascan.core

import com.patascan.core.export.Align
import com.patascan.core.export.Jpeg
import com.patascan.core.export.Paper
import com.patascan.core.export.PdfOptions
import com.patascan.core.export.PdfPage
import com.patascan.core.export.PdfWriter
import com.patascan.core.export.PlacedWord
import com.patascan.core.export.SheetData
import com.patascan.core.export.SheetWriter
import com.patascan.core.export.SlideWriter
import com.patascan.core.export.TextBlock
import com.patascan.core.export.WordPage
import com.patascan.core.export.WordWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory

class ExportTest {

    private val bangla = "বাজেট ২০২৬-২৭ & <নতুন>"

    private fun jpeg(w: Int, h: Int, label: String, gray: Boolean = false): ByteArray {
        val img = BufferedImage(w, h, if (gray) BufferedImage.TYPE_BYTE_GRAY else BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, w, h)
            color = Color.BLACK
            font = Font("SansSerif", Font.PLAIN, 40)
            drawString(label, w / 10, h / 5)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    private fun keep(name: String, data: ByteArray) {
        System.getProperty("patascan.out")?.let { File(it).apply { mkdirs() }.resolve(name).writeBytes(data) }
    }

    private fun pdf(options: PdfOptions, words: Boolean = false): ByteArray {
        val text = if (words) listOf(PlacedWord("Budget", .1f, .15f, .25f, .2f), PlacedWord("বাজেট", .3f, .15f, .45f, .2f)) else emptyList()
        val pages = listOf(jpeg(800, 1100, "Budget page"), jpeg(1100, 700, "Wide page"), jpeg(500, 500, "Gray page", true))
            .map { PdfPage({ ByteArrayInputStream(it) }, text) }
        return ByteArrayOutputStream().also { PdfWriter.write(it, pages, options) }.toByteArray()
    }

    @Test
    fun pdfVariants() {
        for ((name, data) in listOf(
            "plain.pdf" to pdf(PdfOptions(bangla)),
            "a4margin.pdf" to pdf(PdfOptions(bangla, Paper.A4, marginPt = 28f)),
            "search.pdf" to pdf(PdfOptions(bangla), words = true),
            "locked.pdf" to pdf(PdfOptions(bangla, Paper.A4, password = "গোপন-1234"), words = true),
        )) {
            keep(name, data)
            val s = String(data, Charsets.ISO_8859_1)
            assertTrue(s.startsWith("%PDF-1.7"))
            assertTrue(s.trimEnd().endsWith("%%EOF"))
            // Every cross-reference entry must point at the object it names.
            val xref = s.substringAfterLast("startxref\n").substringBefore("\n").toInt()
            val lines = s.substring(xref).lines()
            val count = lines[1].split(' ')[1].toInt()
            for (i in 1 until count) {
                val at = lines[2 + i].substring(0, 10).toInt()
                assertTrue("object $i in $name", s.startsWith("$i 0 obj", at))
            }
            assertEquals(name == "locked.pdf", "/Encrypt" in s)
        }
    }

    @Test
    fun lockedPdfHidesContent() {
        val open = String(pdf(PdfOptions("Secret plan")), Charsets.ISO_8859_1)
        val locked = String(pdf(PdfOptions("Secret plan", password = "x1")), Charsets.ISO_8859_1)
        val title = "FEFF" + "Secret plan".toByteArray(Charsets.UTF_16BE).joinToString("") { "%02X".format(it) }
        assertTrue(title in open)
        assertFalse(title in locked)
        assertFalse("JFIF" in locked)
    }

    @Test
    fun jpegHeader() {
        val j = Jpeg.read(jpeg(321, 123, "x"))
        assertEquals(321, j.width)
        assertEquals(123, j.height)
        assertEquals(3, j.components)
        assertEquals(1, Jpeg.read(jpeg(50, 60, "x", true)).components)
    }

    @Test
    fun officeFilesAreWellFormed() {
        val word = ByteArrayOutputStream().also {
            WordWriter.write(
                it, bangla,
                listOf(
                    WordPage(listOf(TextBlock("নমুনা সমবায় সমিতি", Align.CENTER, bold = true, sizePt = 18f), TextBlock("Line one\nLine <two> & \"three\" \u0001"))),
                    WordPage(listOf(TextBlock("Second page", Align.END)), { jpeg(400, 600, "scan") }),
                ),
            )
        }.toByteArray()
        val sheet = ByteArrayOutputStream().also {
            SheetWriter.write(
                it, bangla,
                listOf(
                    SheetData("Page 1", listOf(listOf("ক্রম", "Item", "Taka"), listOf("1", "Pipe & valve", "3,50,000.75"), listOf("007", "2026-27", "-12")), ruled = true),
                    SheetData("Page 1", listOf(listOf("only one"))),
                    SheetData("a/b:c*", emptyList()),
                ),
            )
        }.toByteArray()
        val slides = ByteArrayOutputStream().also {
            SlideWriter.write(it, bangla, listOf({ jpeg(800, 1100, "one") }, { jpeg(1100, 700, "two") }))
        }.toByteArray()
        keep("t.docx", word)
        keep("t.xlsx", sheet)
        keep("t.pptx", slides)
        for (data in listOf(word, sheet, slides)) {
            val names = HashSet<String>()
            ZipInputStream(ByteArrayInputStream(data)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    assertTrue("duplicate ${e.name}", names.add(e.name))
                    if (e.name.endsWith(".xml") || e.name.endsWith(".rels")) {
                        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(zip.readBytes()))
                    }
                }
            }
            assertTrue("[Content_Types].xml" in names)
        }
    }

    @Test
    fun onlyRealNumbersBecomeNumbers() {
        assertEquals("350000.75", SheetWriter.asNumber("3,50,000.75"))
        assertEquals("1234567", SheetWriter.asNumber("1,234,567"))
        assertEquals("-12", SheetWriter.asNumber("-12"))
        assertEquals("0.5", SheetWriter.asNumber("0.5"))
        for (code in listOf("007", "2026-27", "12/12", "1,2", "", "৩৫০", "12 kg", "1234567890123456")) {
            assertEquals(code, null, SheetWriter.asNumber(code))
        }
        assertEquals("A", SheetWriter.column(0))
        assertEquals("Z", SheetWriter.column(25))
        assertEquals("AA", SheetWriter.column(26))
        assertEquals("AZ", SheetWriter.column(51))
        assertEquals("BA", SheetWriter.column(52))
    }
}
