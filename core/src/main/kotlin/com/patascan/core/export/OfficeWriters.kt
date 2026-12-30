package com.patascan.core.export

import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

enum class Align { START, CENTER, END }

/** A piece of a Word page: a paragraph or a table. */
sealed interface WordPart

class TextBlock(val text: String, val align: Align = Align.START, val bold: Boolean = false, val sizePt: Float = 11f) : WordPart

/** [widths] are the relative widths of the columns. */
class TableBlock(val rows: List<List<String>>, val widths: List<Float>) : WordPart

/** One page of a Word file: its text, optionally with the scan shown above it. */
class WordPage(val blocks: List<WordPart>, val jpeg: (() -> ByteArray)? = null)

/** Writes .docx files. */
object WordWriter {

    fun write(out: OutputStream, title: String, pages: List<WordPage>) = OfficeZip(out).use { zip ->
        val pictures = pages.mapIndexedNotNull { i, p -> p.jpeg?.let { i to it } }
        zip.text(
            "[Content_Types].xml",
            XML + """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                """<Default Extension="xml" ContentType="application/xml"/><Default Extension="jpg" ContentType="image/jpeg"/>""" +
                """<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>""" +
                """<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>""" +
                """<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/></Types>""",
        )
        zip.rootRels("word/document.xml")
        zip.core(title)
        zip.text(
            "word/styles.xml",
            XML + """<w:styles xmlns:w="$W"><w:docDefaults><w:rPrDefault><w:rPr>""" +
                """<w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:eastAsia="Calibri" w:cs="Nirmala UI"/><w:sz w:val="22"/><w:szCs w:val="22"/>""" +
                """<w:lang w:val="en-US" w:bidi="bn-BD"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="264" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>""" +
                """<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style></w:styles>""",
        )
        zip.text(
            "word/_rels/document.xml.rels",
            XML + """<Relationships xmlns="$RELS"><Relationship Id="rIdS" Type="$DOC_REL/styles" Target="styles.xml"/>""" +
                pictures.joinToString("") { (i, _) -> """<Relationship Id="rIdP$i" Type="$DOC_REL/image" Target="media/page${i + 1}.jpg"/>""" } +
                "</Relationships>",
        )
        val body = StringBuilder()
        pages.forEachIndexed { i, page ->
            if (i > 0) body.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
            page.jpeg?.let { body.append(picture(i, it())) }
            for (b in page.blocks) when (b) {
                is TextBlock -> body.append(paragraph(b))
                is TableBlock -> body.append(table(b))
            }
        }
        if (body.isEmpty()) body.append("<w:p/>")
        zip.text(
            "word/document.xml",
            XML + """<w:document xmlns:w="$W" xmlns:r="$DOC_REL" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="$A" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>$body""" +
                """<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="567" w:footer="567" w:gutter="0"/></w:sectPr>""" +
                "</w:body></w:document>",
        )
        for ((i, jpeg) in pictures) zip.stored("word/media/page${i + 1}.jpg", jpeg())
    }

    private fun paragraph(b: TextBlock): String {
        val jc = when (b.align) {
            Align.START -> ""
            Align.CENTER -> """<w:pPr><w:jc w:val="center"/></w:pPr>"""
            Align.END -> """<w:pPr><w:jc w:val="right"/></w:pPr>"""
        }
        val half = (b.sizePt * 2).toInt().coerceIn(12, 96)
        // Bangla letters take the complex-script settings, Latin letters the plain ones: set both.
        val runs = b.text.split('\n').joinToString("<w:br/>") { """<w:t xml:space="preserve">${esc(it)}</w:t>""" }
        val bold = if (b.bold) "<w:b/><w:bCs/>" else ""
        return """<w:p>$jc<w:r><w:rPr>$bold<w:sz w:val="$half"/><w:szCs w:val="$half"/></w:rPr>$runs</w:r></w:p>"""
    }

    private fun table(t: TableBlock): String {
        val cols = t.widths.size
        if (cols == 0 || t.rows.isEmpty()) return ""
        val full = 9638 // Twentieths of a point between the margins of an A4 page.
        val sum = t.widths.sum().coerceAtLeast(1e-4f)
        val widths = t.widths.map { (it / sum * full).toInt().coerceAtLeast(360) }
        val edge = listOf("top", "left", "bottom", "right", "insideH", "insideV")
            .joinToString("") { """<w:$it w:val="single" w:sz="4" w:space="0" w:color="8A9490"/>""" }
        val sb = StringBuilder("""<w:tbl><w:tblPr><w:tblW w:w="${widths.sum()}" w:type="dxa"/><w:tblBorders>$edge</w:tblBorders><w:tblLayout w:type="fixed"/></w:tblPr><w:tblGrid>""")
        for (w in widths) sb.append("""<w:gridCol w:w="$w"/>""")
        sb.append("</w:tblGrid>")
        for (row in t.rows) {
            sb.append("<w:tr>")
            for (c in 0 until cols) {
                val text = row.getOrNull(c).orEmpty()
                val jc = if (SheetWriter.asNumber(text.trim()) != null) """<w:jc w:val="right"/>""" else ""
                val runs = text.split('\n').joinToString("<w:br/>") { """<w:t xml:space="preserve">${esc(it)}</w:t>""" }
                sb.append("""<w:tc><w:tcPr><w:tcW w:w="${widths[c]}" w:type="dxa"/></w:tcPr><w:p><w:pPr><w:spacing w:before="40" w:after="40"/>$jc</w:pPr><w:r>$runs</w:r></w:p></w:tc>""")
            }
            sb.append("</w:tr>")
        }
        // Word needs a paragraph between a table and whatever follows it.
        return sb.append("</w:tbl><w:p/>").toString()
    }

    private fun picture(i: Int, jpeg: ByteArray): String {
        val j = Jpeg.read(jpeg)
        val maxW = 6_120_000.0
        val maxH = 8_900_000.0
        val k = min(maxW / j.width, maxH / j.height)
        val cx = (j.width * k).roundToLong()
        val cy = (j.height * k).roundToLong()
        return """<w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/>""" +
            """<wp:docPr id="${i + 1}" name="Page ${i + 1}"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">""" +
            """<pic:pic><pic:nvPicPr><pic:cNvPr id="${i + 1}" name="page${i + 1}.jpg"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="rIdP$i"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>""" +
            """<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
    }

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
}

class SheetData(val name: String, val rows: List<List<String>>, val ruled: Boolean = false)

/** Writes .xlsx files. Cells that hold a plain number become real numbers so they can be added up. */
object SheetWriter {

    fun write(out: OutputStream, title: String, sheets: List<SheetData>) = OfficeZip(out).use { zip ->
        val list = sheets.ifEmpty { listOf(SheetData("Sheet1", emptyList())) }
        val names = uniqueNames(list.map { it.name })
        zip.text(
            "[Content_Types].xml",
            XML + """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>""" +
                """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                list.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } +
                """<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/></Types>""",
        )
        zip.rootRels("xl/workbook.xml")
        zip.core(title)
        zip.text(
            "xl/workbook.xml",
            XML + """<workbook xmlns="$S" xmlns:r="$DOC_REL"><sheets>""" +
                names.mapIndexed { i, n -> """<sheet name="${esc(n)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") +
                "</sheets></workbook>",
        )
        zip.text(
            "xl/_rels/workbook.xml.rels",
            XML + """<Relationships xmlns="$RELS">""" +
                list.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="$DOC_REL/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
                """<Relationship Id="rIdS" Type="$DOC_REL/styles" Target="styles.xml"/></Relationships>""",
        )
        val side = """style="thin"><color rgb="FF9AA5A1"/>"""
        zip.text(
            "xl/styles.xml",
            XML + """<styleSheet xmlns="$S"><fonts count="1"><font><sz val="11"/><name val="Calibri"/><family val="2"/></font></fonts>""" +
                """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
                """<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border>""" +
                """<border><left $side</left><right $side</right><top $side</top><bottom $side</bottom><diagonal/></border></borders>""" +
                """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
                """<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment vertical="top" wrapText="1"/></xf>""" +
                """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment vertical="top" wrapText="1"/></xf></cellXfs>""" +
                """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""",
        )
        list.forEachIndexed { i, s -> zip.text("xl/worksheets/sheet${i + 1}.xml", sheet(s)) }
    }

    private fun sheet(s: SheetData): String {
        val cols = s.rows.maxOfOrNull { it.size } ?: 0
        val sb = StringBuilder(XML).append("""<worksheet xmlns="$S"><sheetFormatPr defaultRowHeight="15"/>""")
        if (cols > 0) {
            sb.append("<cols>")
            for (c in 0 until cols) {
                val longest = s.rows.maxOf { r -> r.getOrNull(c)?.split('\n')?.maxOfOrNull { it.length } ?: 0 }
                val width = (longest * 1.15 + 2).coerceIn(7.0, 46.0)
                sb.append(String.format(Locale.US, """<col min="%d" max="%d" width="%.1f" customWidth="1"/>""", c + 1, c + 1, width))
            }
            sb.append("</cols>")
        }
        sb.append("<sheetData>")
        val style = if (s.ruled) 1 else 0
        s.rows.forEachIndexed { r, row ->
            sb.append("""<row r="${r + 1}">""")
            for (c in 0 until if (s.ruled) cols else row.size) {
                val v = row.getOrNull(c).orEmpty().trim()
                val ref = column(c) + (r + 1)
                val number = asNumber(v)
                when {
                    v.isEmpty() -> if (s.ruled) sb.append("""<c r="$ref" s="$style"/>""")
                    number != null -> sb.append("""<c r="$ref" s="$style"><v>$number</v></c>""")
                    else -> sb.append("""<c r="$ref" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(v)}</t></is></c>""")
                }
            }
            sb.append("</row>")
        }
        return sb.append("</sheetData></worksheet>").toString()
    }

    /** "3,50,000.75" becomes 350000.75. Codes such as 007 or 2026-27 stay as text. */
    internal fun asNumber(v: String): String? {
        val t = v.replace(" ", "")
        if (!Regex("""-?\d{1,3}(,\d{2,3})*(\.\d+)?|-?\d+(\.\d+)?""").matches(t)) return null
        val plain = t.replace(",", "")
        val digits = plain.removePrefix("-")
        if (digits.length > 1 && digits[0] == '0' && digits[1] != '.') return null
        if (digits.count { it.isDigit() } > 15) return null
        return plain
    }

    internal fun column(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (true) {
            sb.insert(0, 'A' + i % 26)
            i = i / 26 - 1
            if (i < 0) return sb.toString()
        }
    }

    private fun uniqueNames(names: List<String>): List<String> {
        val used = HashSet<String>()
        return names.mapIndexed { i, raw ->
            val base = raw.replace(Regex("""[\\/?*\[\]:]"""), " ").trim().trim('\'').take(26).ifEmpty { "Sheet${i + 1}" }
            var name = base
            var k = 2
            while (!used.add(name.lowercase())) name = "$base (${k++})"
            name
        }
    }

    private const val S = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
}

/** Writes .pptx files with one picture per slide. Pictures are loaded one at a time. */
object SlideWriter {

    fun write(out: OutputStream, title: String, pages: List<() -> ByteArray>, onPage: (Int) -> Unit = {}) = OfficeZip(out).use { zip ->
        require(pages.isNotEmpty()) { "A presentation needs at least one slide" }
        val first = Jpeg.read(pages[0]())
        // The slides take the shape of the first page.
        val longSide = 9_906_000L
        val ratio = (first.width.toDouble() / first.height).coerceIn(0.4, 2.5)
        val cx = if (ratio >= 1) longSide else (longSide * ratio).roundToLong()
        val cy = if (ratio >= 1) (longSide / ratio).roundToLong() else longSide

        val n = pages.size
        zip.text(
            "[Content_Types].xml",
            XML + """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="jpg" ContentType="image/jpeg"/>""" +
                """<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""" +
                """<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""" +
                """<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""" +
                """<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""" +
                (1..n).joinToString("") { """<Override PartName="/ppt/slides/slide$it.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""" } +
                """<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/></Types>""",
        )
        zip.rootRels("ppt/presentation.xml")
        zip.core(title)
        zip.text(
            "ppt/presentation.xml",
            XML + """<p:presentation $NS><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rIdM"/></p:sldMasterIdLst><p:sldIdLst>""" +
                (1..n).joinToString("") { """<p:sldId id="${255 + it}" r:id="rId$it"/>""" } +
                """</p:sldIdLst><p:sldSz cx="$cx" cy="$cy"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""",
        )
        zip.text(
            "ppt/_rels/presentation.xml.rels",
            XML + """<Relationships xmlns="$RELS"><Relationship Id="rIdM" Type="$DOC_REL/slideMaster" Target="slideMasters/slideMaster1.xml"/>""" +
                (1..n).joinToString("") { """<Relationship Id="rId$it" Type="$DOC_REL/slide" Target="slides/slide$it.xml"/>""" } +
                """<Relationship Id="rIdT" Type="$DOC_REL/theme" Target="theme/theme1.xml"/></Relationships>""",
        )
        val empty = """<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>"""
        zip.text(
            "ppt/slideMasters/slideMaster1.xml",
            XML + """<p:sldMaster $NS>$empty<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>""" +
                """<p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>""",
        )
        zip.text(
            "ppt/slideMasters/_rels/slideMaster1.xml.rels",
            XML + """<Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$DOC_REL/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rId2" Type="$DOC_REL/theme" Target="../theme/theme1.xml"/></Relationships>""",
        )
        zip.text(
            "ppt/slideLayouts/slideLayout1.xml",
            XML + """<p:sldLayout $NS type="blank" preserve="1">$empty<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>""",
        )
        zip.text(
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels",
            XML + """<Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$DOC_REL/slideMaster" Target="../slideMasters/slideMaster1.xml"/></Relationships>""",
        )
        zip.text("ppt/theme/theme1.xml", theme())
        pages.forEachIndexed { i, load ->
            onPage(i)
            val jpeg = load()
            val j = Jpeg.read(jpeg)
            val k = min(cx.toDouble() / j.width, cy.toDouble() / j.height)
            val w = (j.width * k).roundToLong()
            val h = (j.height * k).roundToLong()
            zip.text(
                "ppt/slides/slide${i + 1}.xml",
                XML + """<p:sld $NS><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>""" +
                    """<p:pic><p:nvPicPr><p:cNvPr id="2" name="Page ${i + 1}"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>""" +
                    """<p:blipFill><a:blip r:embed="rId2"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>""" +
                    """<p:spPr><a:xfrm><a:off x="${max(0, (cx - w) / 2)}" y="${max(0, (cy - h) / 2)}"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>""" +
                    """</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>""",
            )
            zip.text(
                "ppt/slides/_rels/slide${i + 1}.xml.rels",
                XML + """<Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$DOC_REL/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rId2" Type="$DOC_REL/image" Target="../media/image${i + 1}.jpg"/></Relationships>""",
            )
            zip.stored("ppt/media/image${i + 1}.jpg", jpeg)
        }
    }

    private fun theme(): String {
        fun c(name: String, rgb: String) = """<a:$name><a:srgbClr val="$rgb"/></a:$name>"""
        val fill = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
        val font = """<a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface="Nirmala UI"/>"""
        return XML + """<a:theme xmlns:a="$A" name="PataScan"><a:themeElements><a:clrScheme name="PataScan">""" +
            c("dk1", "000000") + c("lt1", "FFFFFF") + c("dk2", "1C1C1E") + c("lt2", "F2F4F3") + c("accent1", "357260") +
            c("accent2", "52B599") + c("accent3", "4F7DF0") + c("accent4", "F0B93A") + c("accent5", "EB6F52") + c("accent6", "5BB974") +
            c("hlink", "357260") + c("folHlink", "6B6B70") + """</a:clrScheme><a:fontScheme name="PataScan"><a:majorFont>$font</a:majorFont><a:minorFont>$font</a:minorFont></a:fontScheme>""" +
            """<a:fmtScheme name="PataScan"><a:fillStyleLst>$fill$fill$fill</a:fillStyleLst><a:lnStyleLst>""" +
            """<a:ln w="6350">$fill</a:ln><a:ln w="12700">$fill</a:ln><a:ln w="19050">$fill</a:ln></a:lnStyleLst>""" +
            """<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>""" +
            """<a:bgFillStyleLst>$fill$fill$fill</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"""
    }

    private const val NS = """xmlns:a="$A" xmlns:r="$DOC_REL" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main""""
}

private const val XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
private const val RELS = "http://schemas.openxmlformats.org/package/2006/relationships"
private const val DOC_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"

/** Escapes text for XML and drops characters that XML cannot hold. */
internal fun esc(s: String): String {
    val sb = StringBuilder(s.length + 16)
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        i += Character.charCount(cp)
        when {
            cp == '&'.code -> sb.append("&amp;")
            cp == '<'.code -> sb.append("&lt;")
            cp == '>'.code -> sb.append("&gt;")
            cp == '"'.code -> sb.append("&quot;")
            cp == 0x9 || cp == 0xA || cp == 0xD || cp in 0x20..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF -> sb.appendCodePoint(cp)
        }
    }
    return sb.toString()
}

private class OfficeZip(out: OutputStream) : AutoCloseable {
    private val zip = ZipOutputStream(out).apply { setLevel(Deflater.DEFAULT_COMPRESSION) }

    fun text(name: String, body: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(body.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    /** JPEGs are already compressed, so they are packed as quickly as possible. */
    fun stored(name: String, data: ByteArray) {
        zip.setLevel(Deflater.BEST_SPEED)
        zip.putNextEntry(ZipEntry(name))
        zip.write(data)
        zip.closeEntry()
        zip.setLevel(Deflater.DEFAULT_COMPRESSION)
    }

    fun rootRels(main: String) = text(
        "_rels/.rels",
        XML + """<Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$DOC_REL/officeDocument" Target="$main"/>""" +
            """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/></Relationships>""",
    )

    fun core(title: String) = text(
        "docProps/core.xml",
        XML + """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/">""" +
            "<dc:title>${esc(title)}</dc:title><dc:creator>PataScan</dc:creator></cp:coreProperties>",
    )

    override fun close() {
        zip.finish()
        zip.flush()
    }
}
