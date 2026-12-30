package com.patascan.core.text

import com.patascan.core.export.Align
import com.patascan.core.export.PlacedWord
import com.patascan.core.export.TableBlock
import com.patascan.core.export.TextBlock
import com.patascan.core.export.WordPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A word read from a page. Edges run 0..1 from the top-left; [line] and [para] count upwards. */
@Serializable
data class Word(
    @SerialName("t") val text: String,
    @SerialName("l") val left: Float,
    @SerialName("u") val top: Float,
    @SerialName("r") val right: Float,
    @SerialName("b") val bottom: Float,
    @SerialName("n") val line: Int,
    @SerialName("p") val para: Int,
) {
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
    val height: Float get() = bottom - top
}

/** Everything read from one page. [aspect] is page height divided by width. */
@Serializable
data class PageText(val words: List<Word>, val aspect: Float, val language: String = "") {

    val isEmpty: Boolean get() = words.isEmpty()

    fun lines(): List<List<Word>> = words.groupBy { it.line }.toSortedMap().values.toList()

    fun plain(): String {
        val sb = StringBuilder()
        var para = -1
        for (line in lines()) {
            if (sb.isNotEmpty()) sb.append(if (line[0].para != para) "\n\n" else "\n")
            para = line[0].para
            line.joinTo(sb, " ") { it.text }
        }
        return sb.toString()
    }

    fun placed(): List<PlacedWord> = words.map { PlacedWord(it.text, it.left, it.top, it.right, it.bottom) }

    /** Paragraphs for a word processor: wrapped lines are joined, headings keep their size. */
    fun blocks(): List<TextBlock> {
        if (words.isEmpty()) return emptyList()
        val lines = lines()
        val left = lines.map { l -> l.minOf { it.left } }.sorted().let { it[it.size / 5] }
        val right = lines.map { l -> l.maxOf { it.right } }.sorted().let { it[it.size * 4 / 5] }
        val body = median(lines.map { lineHeight(it) })
        val out = ArrayList<TextBlock>()
        for (group in lines.groupBy { it[0].para }.toSortedMap().values) {
            val sb = StringBuilder()
            group.forEachIndexed { i, line ->
                if (i > 0) {
                    // A line that stops well short of the margin was ended on purpose.
                    val before = group[i - 1].maxOf { it.right }
                    sb.append(if (before < right - 0.14f) "\n" else " ")
                }
                line.joinTo(sb, " ") { it.text }
            }
            val gl = group.minOf { l -> l.minOf { it.left } }
            val gr = group.maxOf { l -> l.maxOf { it.right } }
            val insetL = gl - left
            val insetR = right - gr
            val align = when {
                insetL > 0.10f && insetR > 0.05f && abs(insetL - insetR) < 0.09f -> Align.CENTER
                insetL > 0.38f && insetR < 0.10f -> Align.END
                else -> Align.START
            }
            val scale = median(group.map { lineHeight(it) }) / max(body, 1e-4f)
            val size = when {
                scale > 1.8f -> 18f
                scale > 1.35f -> 14f
                else -> 11f
            }
            out += TextBlock(sb.toString(), align, bold = scale > 1.35f, sizePt = size)
        }
        return out
    }

    /**
     * Puts right the numbers of a Bangla list that were read with English letters. Below "১।" and
     * "২।" a line that starts at the same edge with "ol" is item "৩।".
     */
    fun mended(): PageText {
        val out = words.toMutableList()
        var next = 0
        var end = ""
        var edge = 0f
        for (line in words.indices.groupBy { words[it].line }.toSortedMap().values) {
            val first = words[line[0]]
            val item = LIST_NUMBER.matchEntire(first.text)
            if (item != null) {
                next = item.groupValues[1].map { it - '০' }.fold(0) { n, d -> n * 10 + d } + 1
                end = item.groupValues[2]
                edge = first.left
            } else if (next > 1 && abs(first.left - edge) < 0.015f && looksLike(first.text, next) && line.drop(1).any { i -> words[i].text.any { it in BANGLA } }) {
                out[line[0]] = first.copy(text = bangla(next) + end)
                next++
            }
        }
        return copy(words = out)
    }

    private fun looksLike(token: String, number: Int): Boolean {
        val digits = bangla(number)
        val body = token.trimEnd('l', 'L', '1', 'I', '|', '।', '!', '.', ')')
        return body.length == digits.length && body.indices.all { body[it] == digits[it] || body[it] in MISTAKEN[digits[it] - '০'] }
    }

    private fun lineHeight(line: List<Word>) = median(line.map { it.height })

    companion object {
        private val BANGLA = '\u0980'..'\u09FF'
        private val LIST_NUMBER = Regex("([০-৯]{1,2})([।.)])")

        /** What each Bangla digit was seen to be read as when it stands alone before a list item. */
        private val MISTAKEN = arrayOf("oO0", "dsS5>", "2RZ", "oO0©ও", "8", "&cC¢", "uUwWb", "49", "ovVb", ">dS")

        private fun bangla(n: Int) = n.toString().map { '০' + (it - '0') }.joinToString("")

        internal fun median(v: List<Float>): Float = if (v.isEmpty()) 0f else v.sorted()[v.size / 2]
    }
}

/** A ruled line that may lean slightly: positions along the page and where the line sits there. */
@Serializable
class Rule(val at: FloatArray, val pos: FloatArray) {
    val start: Float get() = at.first()
    val end: Float get() = at.last()

    fun spans(t: Float, slack: Float) = t >= start - slack && t <= end + slack

    fun position(t: Float): Float {
        if (t <= at.first()) return pos.first()
        if (t >= at.last()) return pos.last()
        for (i in 1 until at.size) if (t <= at[i]) {
            val k = (t - at[i - 1]) / (at[i] - at[i - 1])
            return pos[i - 1] + (pos[i] - pos[i - 1]) * k
        }
        return pos.last()
    }
}

/** The ruled lines of a table, in page units 0..1. */
@Serializable
class Grid(val columns: List<Rule>, val rows: List<Rule>) {
    val top: Float get() = rows.first().pos.average().toFloat()
    val bottom: Float get() = rows.last().pos.average().toFloat()
}

/** What was read from a page: its words and, when it has one, the lines of its table. */
@Serializable
class Reading(val text: PageText, val grid: Grid? = null) {

    /** Rows of cells for a spreadsheet. */
    fun rows(): List<List<String>> = TableReader.read(text, grid)

    /** Paragraphs and tables for a word processor. */
    fun parts(): List<WordPart> = TableReader.parts(text, grid)

    /** Running text. Cells of a table are set apart by tabs, so it can be pasted into a spreadsheet. */
    fun plain(): String = parts().joinToString("\n\n") { part ->
        when (part) {
            is TextBlock -> part.text
            is TableBlock -> part.rows.joinToString("\n") { row -> row.joinToString("\t") { it.replace('\n', ' ') }.trimEnd() }
        }
    }
}

/** Finds printed tables and sorts the words of a page into rows and columns. */
object TableReader {

    private const val INK = 176

    // A point t along a line and p across it. Plain lambdas would turn each of the millions of numbers into an object.
    private fun interface Ink {
        fun at(t: Int, p: Int): Boolean
    }

    private fun interface Index {
        fun of(t: Int, p: Int): Int
    }

    /**
     * Looks for ruled lines on an even-lit grey page.
     *
     * Bangla letters hang from a solid headline that looks just like a short rule, so a row line
     * only counts when it runs unbroken for a good part of the page: words always leave gaps.
     */
    fun findGrid(gray: ByteArray, w: Int, h: Int): Grid? {
        val s = max(1, max(w, h) / 1300)
        val mw = w / s
        val mh = h / s
        if (mw < 60 || mh < 60) return null
        // Shrink by keeping the darkest pixel, so hairlines survive.
        val ink = BooleanArray(mw * mh)
        for (y in 0 until mh) for (x in 0 until mw) {
            var v = 255
            for (dy in 0 until s) for (dx in 0 until s) {
                v = min(v, gray[(y * s + dy) * w + x * s + dx].toInt() and 255)
            }
            ink[y * mw + x] = v < INK
        }
        val columns = rules(mh, mw, 44, minSpan = 2) { t, p -> ink[t * mw + p] }
        val rows = rules(mw, mh, 36, minSpan = 6) { t, p -> ink[p * mw + t] }
        if (columns.size < 2 || rows.size < 2) return null

        // Keep the lines that belong together: rows crossed by columns and the other way round.
        val slack = 0.03f
        val usedRows = rows.filter { r ->
            columns.count { c -> r.spans(c.position(r.position(0.5f)), slack) && c.spans(r.position(c.position(0.5f)), slack) } >= 2
        }.sortedBy { it.position(0.5f) }
        if (usedRows.size < 2) return null
        val y0 = usedRows.first().position(0.5f)
        val y1 = usedRows.last().position(0.5f)
        val usedCols = columns.filter { c -> c.end > y0 - slack && c.start < y1 + slack }.sortedBy { it.position((y0 + y1) / 2) }
        return if (usedCols.size < 2) null else Grid(usedCols, usedRows)
    }

    /** Lines that run along [t] (length [tn]) at a steady position p (0 until [pn]). */
    private fun rules(tn: Int, pn: Int, bands: Int, minSpan: Int, ink: Ink): List<Rule> {
        class Track(var last: Int, var pos: Float) {
            val at = ArrayList<Float>()
            val ps = ArrayList<Float>()
        }

        val done = ArrayList<Track>()
        var open = ArrayList<Track>()
        for (b in 0 until bands) {
            val t0 = tn * b / bands
            val t1 = tn * (b + 1) / bands
            val need = ((t1 - t0) * 0.88f).toInt()
            val hits = ArrayList<Float>()
            var p = 0
            while (p < pn) {
                if (covered(t0, t1, p, pn, ink) >= need) {
                    val from = p
                    while (p < pn && covered(t0, t1, p, pn, ink) >= need) p++
                    // Anything thicker than a rule is a filled shape.
                    if (p - from <= 9) hits += (from + p - 1) / 2f
                } else {
                    p++
                }
            }
            val mid = (t0 + t1) / 2f
            val free = hits.toMutableList()
            for (tr in open) {
                val near = free.minByOrNull { abs(it - tr.pos) } ?: continue
                if (abs(near - tr.pos) <= 3.2f && b - tr.last <= 2) {
                    free.remove(near)
                    tr.last = b
                    tr.pos = near
                    tr.at += mid
                    tr.ps += near
                }
            }
            val still = ArrayList<Track>()
            for (tr in open) if (b - tr.last <= 2) still += tr else done += tr
            for (f in free) still += Track(b, f).also {
                it.at += mid
                it.ps += f
            }
            open = still
        }
        done += open
        val half = 0.5f / bands
        return done.filter { it.at.size >= minSpan }.map { tr ->
            val n = tr.at.size
            val at = FloatArray(n) { tr.at[it] / tn }
            // Bands are measured at their middle; the line itself reaches their edges.
            at[0] = max(0f, at[0] - half)
            at[n - 1] = min(1f, at[n - 1] + half)
            Rule(at, FloatArray(n) { (tr.ps[it] + 0.5f) / pn })
        }
    }

    private fun covered(t0: Int, t1: Int, p: Int, pn: Int, ink: Ink): Int {
        var n = 0
        for (t in t0 until t1) if (ink.at(t, p) || (p + 1 < pn && ink.at(t, p + 1))) n++
        return n
    }

    /**
     * Paints over the ruled lines so the reader does not mistake them for letters. The paint has
     * the tone of the paper: even a slightly brighter stripe is read as a bracket now and then.
     */
    fun eraseGrid(px: IntArray, w: Int, h: Int, grid: Grid) {
        val tones = IntArray(256)
        for (p in px) tones[p and 255]++
        val paper = (0xFF shl 24) or tones.indices.maxBy { tones[it] } * 0x010101
        for (c in grid.columns) wipe(px, c, h, w, max(w, h), paper) { t, p -> t * w + p }
        for (l in grid.rows) wipe(px, l, w, h, max(w, h), paper) { t, p -> p * w + t }
    }

    private fun wipe(px: IntArray, rule: Rule, tn: Int, pn: Int, longest: Int, paper: Int, index: Index) {
        val r = max(3, longest / 560)
        fun near(t: Int): IntRange {
            val p = (rule.position(t.toFloat() / tn) * pn).toInt()
            return max(0, p - r)..min(pn - 1, p + r)
        }

        var from = (rule.start * tn).toInt().coerceIn(0, tn - 1)
        var to = (rule.end * tn).toInt().coerceIn(0, tn - 1)
        // Rules are measured in bands, so the last stretch of a line can lie beyond its known end.
        val reach = tn / 30
        val first = max(0, from - reach)
        while (from > first && near(from - 1).any { px[index.of(from - 1, it)] and 255 < INK }) from--
        val last = min(tn - 1, to + reach)
        while (to < last && near(to + 1).any { px[index.of(to + 1, it)] and 255 < INK }) to++
        for (t in from..to) for (p in near(t)) px[index.of(t, p)] = paper
    }

    /** A cell of a ruled table, in page units 0..1. */
    class Cell(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** Cells that visibly hold ink although no word was read in them, so they can be read again. */
    fun unreadCells(gray: ByteArray, w: Int, h: Int, page: PageText, grid: Grid): List<Cell> {
        val out = ArrayList<Cell>()
        for (r in 0 until grid.rows.size - 1) for (c in 0 until grid.columns.size - 1) {
            val midY = (grid.rows[r].position(0.5f) + grid.rows[r + 1].position(0.5f)) / 2
            val l = grid.columns[c].position(midY)
            val rr = grid.columns[c + 1].position(midY)
            if (!grid.columns[c].spans(midY, 0.012f) || !grid.columns[c + 1].spans(midY, 0.012f)) continue
            val midX = (l + rr) / 2
            val t = grid.rows[r].position(midX)
            val b = grid.rows[r + 1].position(midX)
            if (page.words.any { it.centerX in l..rr && it.centerY in t..b }) continue
            val pad = max(4, max(w, h) / 420)
            val x0 = (l * w).toInt() + pad
            val x1 = (rr * w).toInt() - pad
            val y0 = (t * h).toInt() + pad
            val y1 = (b * h).toInt() - pad
            if (x1 - x0 < 8 || y1 - y0 < 8) continue
            var dark = 0
            for (y in y0 until y1) for (x in x0 until x1) if ((gray[y * w + x].toInt() and 255) < 140) dark++
            if (dark > max(24, (x1 - x0) * (y1 - y0) / 700)) {
                out += Cell(x0.toFloat() / w, y0.toFloat() / h, x1.toFloat() / w, y1.toFloat() / h)
            }
        }
        return out
    }

    /** True for leftovers of ruled lines that a reader reports as characters. */
    fun isLineArt(token: String): Boolean = token.all { it in "|¦[]{}_—–-=~‘’'`\"“”«»<>" } && token.any { it in "|¦[]{}_—–=~" }

    /** Rows of cells for a spreadsheet. Text above and below a ruled table keeps its own rows. */
    fun read(page: PageText, grid: Grid?): List<List<String>> {
        val words = page.words.filterNot { isLineArt(it.text) }
        if (words.isEmpty()) return emptyList()
        return if (grid != null) ruled(words, grid) else spaced(words, page.aspect)
    }

    /** The page for a word processor: paragraphs, with a ruled table kept as a table. */
    fun parts(page: PageText, grid: Grid?): List<WordPart> {
        if (grid == null) return page.blocks()
        val sorted = Sorted(page.words.filterNot { isLineArt(it.text) }, grid)
        fun paragraphs(words: List<Word>) = PageText(words, page.aspect, page.language).blocks()
        val mid = (grid.top + grid.bottom) / 2
        val at = grid.columns.map { it.position(mid) }
        return paragraphs(sorted.above) + TableBlock(sorted.table(), at.zipWithNext { a, b -> max(0.01f, b - a) }) + paragraphs(sorted.below)
    }

    private fun ruled(words: List<Word>, grid: Grid): List<List<String>> {
        val sorted = Sorted(words, grid)
        fun loose(w: List<Word>) = byLine(w).map { l -> listOf(l.joinToString(" ") { it.text }) }
        return loose(sorted.above) + sorted.table() + loose(sorted.below)
    }

    /** Words put into the cells of a ruled table, and those outside it. */
    private class Sorted(words: List<Word>, grid: Grid) {
        private val cols = grid.columns.size - 1
        private val rows = grid.rows.size - 1
        private val cells = Array(rows) { Array(cols) { ArrayList<Word>() } }
        val above = ArrayList<Word>()
        val below = ArrayList<Word>()

        init {
            for (word in words) place(word, grid)
        }

        private fun place(word: Word, grid: Grid) {
            val r = grid.rows.indexOfLast { it.position(word.centerX) <= word.centerY }
            if (r < 0) {
                above += word
                return
            }
            if (r >= rows) {
                below += word
                return
            }
            // A sliver of a column line that survived cleaning reads as a lone stroke.
            val stroke = word.text.length == 1 && word.text[0] in "Il1!/\\।" &&
                grid.columns.any { abs(it.position(word.centerY) - word.centerX) < 0.008f }
            if (stroke) return
            // A column line missing at this height means the cells on both sides are joined.
            val c = grid.columns.indices.lastOrNull { i ->
                grid.columns[i].let { it.spans(word.centerY, 0.012f) && it.position(word.centerY) <= word.centerX }
            } ?: 0
            cells[r][min(c, cols - 1)] += word
        }

        fun table(): List<List<String>> = withoutStrayBrackets(
            cells.map { row -> row.map { cell -> byLine(cell).joinToString("\n") { l -> l.joinToString(" ") { it.text } } } },
        )
    }

    private val PLAIN_NUMBER = Regex("[-+]?[0-9০-৯][0-9০-৯.,/%]*")
    private val BRACKETED = Regex("([-+]?[0-9০-৯][0-9০-৯.,/%]*) ?[)}\\]|]")

    /**
     * In the wide gap behind a short number the reader sometimes sees a bracket that is not there.
     * It is dropped where the other numbers of the column have none, so "1)", "2)", "3)" stay.
     */
    internal fun withoutStrayBrackets(rows: List<List<String>>): List<List<String>> {
        val stray = List(rows.maxOfOrNull { it.size } ?: 0) { c ->
            val column = rows.mapNotNull { it.getOrNull(c) }
            column.count(PLAIN_NUMBER::matches) > column.count(BRACKETED::matches)
        }
        return rows.map { row -> row.mapIndexed { c, cell -> if (stray[c]) BRACKETED.matchEntire(cell)?.groupValues?.get(1) ?: cell else cell } }
    }

    /** No ruled lines: columns are where nearly every row leaves the same gap. */
    private fun spaced(words: List<Word>, aspect: Float): List<List<String>> {
        val lines = byLine(words)
        // Heights are in page heights; gaps between words are in page widths.
        val height = PageText.median(words.map { it.height }) * aspect

        class Piece(val left: Float, var right: Float, val text: StringBuilder)

        val split = lines.map { line ->
            val pieces = ArrayList<Piece>()
            for (word in line) {
                val last = pieces.lastOrNull()
                if (last != null && word.left - last.right < max(height, word.height * aspect) * 0.85f) {
                    last.right = word.right
                    last.text.append(' ').append(word.text)
                } else {
                    pieces += Piece(word.left, word.right, StringBuilder(word.text))
                }
            }
            pieces
        }
        val table = split.filter { it.size >= 2 }
        if (table.size < 2) return split.map { l -> l.map { it.text.toString() } }

        val bins = 400
        val cover = IntArray(bins)
        for (l in table) for (p in l) {
            for (i in (p.left * bins).toInt().coerceIn(0, bins - 1)..(p.right * bins).toInt().coerceIn(0, bins - 1)) cover[i]++
        }
        val limit = max(0, (table.size * 0.08f).toInt())
        val cuts = ArrayList<Float>()
        var i = 0
        var seen = false
        while (i < bins) {
            if (cover[i] > limit) {
                seen = true
                i++
                continue
            }
            val from = i
            while (i < bins && cover[i] <= limit) i++
            if (seen && i < bins) cuts += (from + i) / 2f / bins
        }
        return split.map { l ->
            val row = Array(cuts.size + 1) { StringBuilder() }
            for (p in l) {
                // Placed by where the piece begins, so a wide heading stays in its first column.
                val c = cuts.count { it <= p.left + height * 0.3f }
                if (row[c].isNotEmpty()) row[c].append(' ')
                row[c].append(p.text)
            }
            row.map { it.toString() }.dropLastWhile { it.isEmpty() }
        }
    }

    /** Groups words into text lines by height on the page, each line left to right. */
    private fun byLine(words: List<Word>): List<List<Word>> {
        val lines = ArrayList<MutableList<Word>>()
        for (word in words.sortedBy { it.centerY }) {
            val line = lines.lastOrNull()
            val fits = line != null && line.map { it.centerY }.average().toFloat().let { c ->
                abs(word.centerY - c) < 0.55f * max(word.height, PageText.median(line.map { it.height }))
            }
            if (fits) line!!.add(word) else lines += mutableListOf(word)
        }
        return lines.map { l -> l.sortedBy { it.left } }
    }
}
