package com.patascan.core.export

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.min

/** A recognised word and where it sits on the page, all coordinates 0..1 from the top-left. */
class PlacedWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** One page: a JPEG that is embedded as it is, plus optional invisible text for searching. */
class PdfPage(val open: () -> InputStream, val words: List<PlacedWord> = emptyList())

enum class Paper(val widthPt: Float, val heightPt: Float) {
    /** The page takes the shape of the scan, as wide as A4. */
    FIT(595.28f, 0f),
    A4(595.28f, 841.89f),
    A3(841.89f, 1190.55f),
    A5(419.53f, 595.28f),
    LETTER(612f, 792f),
    LEGAL(612f, 1008f),
}

class PdfOptions(
    val title: String,
    val paper: Paper = Paper.FIT,
    val marginPt: Float = 0f,
    /** When set, pages take the exact size the pictures have in print at this resolution. */
    val dpi: Int? = null,
    /** When set, the file is encrypted with AES-256 and opens only with this password. */
    val password: String? = null,
    val created: Date = Date(),
)

/**
 * Writes PDF files made of scanned pages. Pages are streamed one at a time, so a long document
 * never has to fit in memory.
 */
object PdfWriter {

    fun write(out: OutputStream, pages: List<PdfPage>, options: PdfOptions, onPage: (Int) -> Unit = {}) {
        require(pages.isNotEmpty()) { "A PDF needs at least one page" }
        val doc = Doc(out, options.password?.takeIf { it.isNotEmpty() }?.let { Lock(it) })
        doc.raw("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n")

        val catalog = doc.reserve()
        val tree = doc.reserve()
        val info = doc.reserve()
        val searchable = pages.any { it.words.isNotEmpty() }
        val font = if (searchable) doc.glyphlessFont() else 0

        val pageIds = ArrayList<Int>(pages.size)
        pages.forEachIndexed { index, page ->
            val jpeg = page.open().use { it.readBytes() }
            val meta = Jpeg.read(jpeg)
            val image = doc.reserve()
            val space = when (meta.components) {
                1 -> "/DeviceGray"
                4 -> "/DeviceCMYK /Decode [1 0 1 0 1 0 1 0]"
                else -> "/DeviceRGB"
            }
            doc.stream(
                image,
                "/Type /XObject /Subtype /Image /Width ${meta.width} /Height ${meta.height} " +
                    "/ColorSpace $space /BitsPerComponent 8 /Filter /DCTDecode",
                jpeg,
            )

            val place = layout(meta.width, meta.height, options)
            val content = StringBuilder()
            content.append("q ").num(place.w).append("0 0 ").num(place.h).num(place.x).num(place.y).append("cm /Im Do Q\n")
            if (page.words.isNotEmpty()) appendWords(content, page.words, place)
            val contentId = doc.reserve()
            doc.stream(contentId, "/Filter /FlateDecode", deflate(content.toString().toByteArray(Charsets.ISO_8859_1)))

            val pageId = doc.reserve()
            pageIds += pageId
            val fonts = if (page.words.isNotEmpty()) "/Font << /F0 $font 0 R >> " else ""
            doc.obj(
                pageId,
                "<< /Type /Page /Parent $tree 0 R /MediaBox [0 0 ${n(place.pageW)} ${n(place.pageH)}] " +
                    "/Resources << /XObject << /Im $image 0 R >> $fonts>> /Contents $contentId 0 R >>",
            )
            onPage(index + 1)
        }

        doc.obj(tree, "<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>")
        doc.obj(
            catalog,
            "<< /Type /Catalog /Pages $tree 0 R /ViewerPreferences << /DisplayDocTitle true >> " +
                "/Extensions << /ADBE << /BaseVersion /1.7 /ExtensionLevel 8 >> >> >>",
        )
        val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(options.created)
        doc.obj(
            info,
            "<< /Title ${doc.text(options.title)} /Producer ${doc.text("PataScan")} /Creator ${doc.text("PataScan")} " +
                "/CreationDate ${doc.bytes("D:${stamp}Z".toByteArray())} >>",
        )
        doc.finish(catalog, info)
    }

    private class Place(val x: Float, val y: Float, val w: Float, val h: Float, val pageW: Float, val pageH: Float)

    private fun layout(imageW: Int, imageH: Int, o: PdfOptions): Place {
        if (o.dpi != null) {
            val w = imageW * 72f / o.dpi
            val h = imageH * 72f / o.dpi
            return Place(0f, 0f, w, h, w, h)
        }
        val landscape = imageW > imageH * 1.05f
        if (o.paper == Paper.FIT) {
            // A4 width for upright pages, A4 height for sideways ones, so pages look alike on screen.
            val longA4 = Paper.A4.heightPt
            val w = if (landscape) longA4 else min(Paper.A4.widthPt, 14_000f * imageW / imageH)
            val inner = w - 2 * o.marginPt
            val h = inner * imageH / imageW
            return Place(o.marginPt, o.marginPt, inner, h, w, h + 2 * o.marginPt)
        }
        val pw = if (landscape) o.paper.heightPt else o.paper.widthPt
        val ph = if (landscape) o.paper.widthPt else o.paper.heightPt
        val k = min((pw - 2 * o.marginPt) / imageW, (ph - 2 * o.marginPt) / imageH)
        val w = imageW * k
        val h = imageH * k
        return Place((pw - w) / 2, (ph - h) / 2, w, h, pw, ph)
    }

    /** Invisible text laid over the picture, one word at a time, stretched to match. */
    private fun appendWords(sb: StringBuilder, words: List<PlacedWord>, p: Place) {
        sb.append("BT 3 Tr\n")
        for (word in words) {
            val text = word.text.trim()
            if (text.isEmpty()) continue
            val boxW = max(1f, (word.right - word.left) * p.w)
            val size = max(1f, (word.bottom - word.top) * p.h)
            // Every glyph of the font is half an em wide.
            val stretch = 100f * boxW / (text.length * 0.5f * size)
            sb.append("/F0 ").num(size).append("Tf ").num(stretch).append("Tz 1 0 0 1 ")
                .num(p.x + word.left * p.w).num(p.y + p.h - word.bottom * p.h + size * 0.2f).append("Tm <")
            for (c in "$text ") sb.append(String.format(Locale.US, "%04X", c.code))
            sb.append("> Tj\n")
        }
        sb.append("ET\n")
    }

    private fun StringBuilder.num(v: Float) = append(n(v)).append(' ')

    private fun n(v: Float): String = String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    private fun deflate(data: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        DeflaterOutputStream(o, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(data) }
        return o.toByteArray()
    }

    // ---- file structure --------------------------------------------------------------------

    private class Doc(private val out: OutputStream, private val lock: Lock?) {
        private var position = 0L
        private val offsets = ArrayList<Long>().apply { add(0L) }

        fun reserve(): Int {
            offsets += -1L
            return offsets.size - 1
        }

        fun raw(s: String) = raw(s.toByteArray(Charsets.ISO_8859_1))

        private fun raw(b: ByteArray) {
            out.write(b)
            position += b.size
        }

        fun obj(id: Int, body: String) {
            offsets[id] = position
            raw("$id 0 obj\n$body\nendobj\n")
        }

        fun stream(id: Int, dict: String, data: ByteArray) {
            val body = lock?.encrypt(data) ?: data
            offsets[id] = position
            raw("$id 0 obj\n<< $dict /Length ${body.size} >>\nstream\n")
            raw(body)
            raw("\nendstream\nendobj\n")
        }

        /** A text string, readable in any script. */
        fun text(s: String) = bytes(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + s.toByteArray(Charsets.UTF_16BE))

        fun bytes(b: ByteArray) = "<" + hex(lock?.encrypt(b) ?: b) + ">"

        fun glyphlessFont(): Int {
            val file = reserve()
            val ttf = PdfWriter::class.java.getResourceAsStream("/patascan/glyphless.ttf")!!.use { it.readBytes() }
            stream(file, "/Filter /FlateDecode /Length1 ${ttf.size}", deflate(ttf))
            val map = reserve()
            // Every character code points at the font's one blank glyph.
            stream(map, "/Filter /FlateDecode", deflate(ByteArray(131072) { if (it % 2 == 1) 1 else 0 }))
            val unicode = reserve()
            val cmap = "/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n" +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n" +
                "/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n" +
                "1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n" +
                "1 beginbfrange\n<0000> <FFFF> <0000>\nendbfrange\n" +
                "endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n"
            stream(unicode, "/Filter /FlateDecode", deflate(cmap.toByteArray()))
            val descriptor = reserve()
            obj(
                descriptor,
                "<< /Type /FontDescriptor /FontName /GlyphLessFont /Flags 5 /FontBBox [0 0 500 1000] /ItalicAngle 0 " +
                    "/Ascent 1000 /Descent -1 /CapHeight 1000 /StemV 80 /FontFile2 $file 0 R >>",
            )
            val cid = reserve()
            obj(
                cid,
                "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /GlyphLessFont /CIDToGIDMap $map 0 R " +
                    "/CIDSystemInfo << /Registry ${bytes("Adobe".toByteArray())} /Ordering ${bytes("Identity".toByteArray())} /Supplement 0 >> " +
                    "/FontDescriptor $descriptor 0 R /DW 500 >>",
            )
            val font = reserve()
            obj(
                font,
                "<< /Type /Font /Subtype /Type0 /BaseFont /GlyphLessFont /Encoding /Identity-H " +
                    "/DescendantFonts [$cid 0 R] /ToUnicode $unicode 0 R >>",
            )
            return font
        }

        fun finish(catalog: Int, info: Int) {
            var encrypt = ""
            if (lock != null) {
                val id = reserve()
                offsets[id] = position
                raw("$id 0 obj\n${lock.dictionary()}\nendobj\n")
                encrypt = " /Encrypt $id 0 R"
            }
            val start = position
            val sb = StringBuilder("xref\n0 ${offsets.size}\n0000000000 65535 f \n")
            for (i in 1 until offsets.size) sb.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i]))
            raw(sb.toString())
            val fileId = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
            raw("trailer\n<< /Size ${offsets.size} /Root $catalog 0 R /Info $info 0 R /ID [<$fileId> <$fileId>]$encrypt >>\n")
            raw("startxref\n$start\n%%EOF\n")
            out.flush()
        }
    }

    private fun hex(b: ByteArray): String {
        val digits = "0123456789ABCDEF"
        val sb = StringBuilder(b.size * 2)
        for (v in b) sb.append(digits[v.toInt() shr 4 and 15]).append(digits[v.toInt() and 15])
        return sb.toString()
    }

    // ---- password protection: ISO 32000-2, revision 6 (AES-256) -------------------------------

    private class Lock(password: String) {
        private val random = SecureRandom()
        private val key = bytes(32)
        private val pass = java.text.Normalizer.normalize(password, java.text.Normalizer.Form.NFKC)
            .toByteArray(Charsets.UTF_8).let { it.copyOf(min(127, it.size)) }
        private val u: ByteArray
        private val ue: ByteArray
        private val o: ByteArray
        private val oe: ByteArray
        private val perms: ByteArray
        private val flags = -4 // everything allowed once the password is known

        init {
            // The owner key is random: there is no second password that could open the file.
            val owner = bytes(32)
            val uv = bytes(8)
            val uk = bytes(8)
            u = hash(pass, uv, ByteArray(0)) + uv + uk
            ue = cbc(hash(pass, uk, ByteArray(0)), ByteArray(16), key, "AES/CBC/NoPadding")
            val ov = bytes(8)
            val ok = bytes(8)
            o = hash(owner, ov, u) + ov + ok
            oe = cbc(hash(owner, ok, u), ByteArray(16), key, "AES/CBC/NoPadding")
            val p = ByteArray(16)
            for (i in 0..3) p[i] = (flags shr (8 * i)).toByte()
            for (i in 4..7) p[i] = -1
            p[8] = 'T'.code.toByte()
            p[9] = 'a'.code.toByte()
            p[10] = 'd'.code.toByte()
            p[11] = 'b'.code.toByte()
            bytes(4).copyInto(p, 12)
            perms = Cipher.getInstance("AES/ECB/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
                doFinal(p)
            }
        }

        fun encrypt(data: ByteArray): ByteArray {
            val iv = bytes(16)
            return iv + cbc(key, iv, data, "AES/CBC/PKCS5Padding")
        }

        fun dictionary() = "<< /Filter /Standard /V 5 /R 6 /Length 256 /P $flags /EncryptMetadata true " +
            "/CF << /StdCF << /AuthEvent /DocOpen /CFM /AESV3 /Length 32 >> >> /StmF /StdCF /StrF /StdCF " +
            "/U <${hex(u)}> /UE <${hex(ue)}> /O <${hex(o)}> /OE <${hex(oe)}> /Perms <${hex(perms)}> >>"

        private fun bytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

        private fun cbc(k: ByteArray, iv: ByteArray, data: ByteArray, mode: String): ByteArray =
            Cipher.getInstance(mode).run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(iv))
                doFinal(data)
            }

        /** Algorithm 2.B: deliberately slow, so guessing passwords is slow too. */
        private fun hash(password: ByteArray, salt: ByteArray, user: ByteArray): ByteArray {
            var k = MessageDigest.getInstance("SHA-256").digest(password + salt + user)
            var round = 0
            while (true) {
                val block = password + k + user
                val k1 = ByteArray(block.size * 64)
                for (i in 0 until 64) block.copyInto(k1, i * block.size)
                val e = cbc(k.copyOf(16), k.copyOfRange(16, 32), k1, "AES/CBC/NoPadding")
                var sum = 0
                for (i in 0 until 16) sum += e[i].toInt() and 255
                val algorithm = when (sum % 3) {
                    0 -> "SHA-256"
                    1 -> "SHA-384"
                    else -> "SHA-512"
                }
                k = MessageDigest.getInstance(algorithm).digest(e)
                round++
                if (round >= 64 && (e.last().toInt() and 255) <= round - 32) break
            }
            return k.copyOf(32)
        }
    }
}

/** The few facts about a JPEG that a container format has to repeat. */
class Jpeg(val width: Int, val height: Int, val components: Int) {
    companion object {
        fun read(b: ByteArray): Jpeg {
            require(b.size > 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) { "Not a JPEG" }
            var i = 2
            while (i + 9 < b.size) {
                if (b[i] != 0xFF.toByte()) {
                    i++
                    continue
                }
                val marker = b[i + 1].toInt() and 255
                if (marker == 0xFF) {
                    i++
                    continue
                }
                if (marker in 0xD0..0xD9 || marker == 1) {
                    i += 2
                    continue
                }
                val length = (b[i + 2].toInt() and 255 shl 8) or (b[i + 3].toInt() and 255)
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    val h = (b[i + 5].toInt() and 255 shl 8) or (b[i + 6].toInt() and 255)
                    val w = (b[i + 7].toInt() and 255 shl 8) or (b[i + 8].toInt() and 255)
                    return Jpeg(w, h, b[i + 9].toInt() and 255)
                }
                i += 2 + length
            }
            error("JPEG has no size information")
        }
    }
}
