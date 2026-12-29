package com.patascan.core.imaging

import kotlinx.serialization.Serializable
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

@Serializable
enum class ScanFilter { ORIGINAL, MAGIC, NO_SHADOW, LIGHTEN, GRAY, BLACK_WHITE, SAVE_INK }

/** Fine tuning on top of a filter. Each value runs from -1 to 1; 0 leaves the picture alone. */
@Serializable
data class Tuning(val brightness: Float = 0f, val contrast: Float = 0f, val sharpness: Float = 0f) {
    val isNeutral: Boolean get() = brightness == 0f && contrast == 0f && sharpness == 0f
}

/** Ink colours that "remove ink" can lift off a page. */
enum class InkColor { BLUE, RED, GREEN, ANY }

/**
 * Page clean-up on packed ARGB pixels. All methods change [px] in place.
 *
 * The heart of it is [Lighting]: a coarse map of how bright blank paper is in each part of the
 * page. Dividing by it turns the paper evenly white and takes shadows out with it.
 */
object Filters {

    private val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 6)
    private val pool: ExecutorService by lazy {
        Executors.newFixedThreadPool(cores) { r -> Thread(r, "filter").apply { isDaemon = true } }
    }

    fun apply(px: IntArray, w: Int, h: Int, filter: ScanFilter, tuning: Tuning = Tuning()) {
        when (filter) {
            ScanFilter.ORIGINAL -> Unit
            ScanFilter.MAGIC -> clean(px, w, h, low = 44, high = 226, gamma = 1.12, saturation = 1.35f)
            ScanFilter.NO_SHADOW -> clean(px, w, h, low = 8, high = 246, gamma = 1.0, saturation = 1.05f, keepTint = true)
            ScanFilter.LIGHTEN -> clean(px, w, h, low = 0, high = 224, gamma = 0.82, saturation = 1.0f)
            ScanFilter.GRAY -> gray(px, w, h)
            ScanFilter.BLACK_WHITE -> blackWhite(px, w, h, ink = 0)
            ScanFilter.SAVE_INK -> blackWhite(px, w, h, ink = 96)
        }
        if (!tuning.isNeutral) tune(px, w, h, tuning)
    }

    /** Whitens the paper, deepens the ink and keeps colour. */
    private fun clean(
        px: IntArray, w: Int, h: Int, low: Int, high: Int, gamma: Double, saturation: Float, keepTint: Boolean = false,
    ) {
        val light = Lighting.of(px, w, h, keepTint)
        val curve = IntArray(256) { v ->
            val t = ((v - low).toDouble() / (high - low)).coerceIn(0.0, 1.0)
            (255 * t.pow(gamma)).roundToInt()
        }
        rows(h) { y0, y1 ->
            val row = light.Row()
            for (y in y0 until y1) {
                row.seek(y)
                var i = y * w
                for (x in 0 until w) {
                    row.at(x)
                    val p = px[i]
                    var r = curve[min(255, (p shr 16 and 255) * row.gainR shr 12)]
                    var g = curve[min(255, (p shr 8 and 255) * row.gainG shr 12)]
                    var b = curve[min(255, (p and 255) * row.gainB shr 12)]
                    if (saturation != 1f) {
                        val y8 = (77 * r + 150 * g + 29 * b) shr 8
                        r = clamp(y8 + ((r - y8) * saturation).toInt())
                        g = clamp(y8 + ((g - y8) * saturation).toInt())
                        b = clamp(y8 + ((b - y8) * saturation).toInt())
                    }
                    px[i++] = OPAQUE or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }

    private fun gray(px: IntArray, w: Int, h: Int) {
        val y = evenGray(px, w, h)
        val curve = IntArray(256) { v -> (255 * ((v - 26) / 214.0).coerceIn(0.0, 1.0).pow(1.05)).roundToInt() }
        rows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val v = curve[y[i].toInt() and 255]
                px[i] = OPAQUE or v * 0x010101
            }
        }
    }

    /**
     * Two-tone text. The cut-off follows the ink on this page, and a narrow ramp around it keeps
     * letter edges smooth when printed or zoomed.
     * @param ink how light the "black" is, 0 for solid black
     */
    private fun blackWhite(px: IntArray, w: Int, h: Int, ink: Int) {
        val y = soften(evenGray(px, w, h), w, h)
        val cut = inkThreshold(y, w, h)
        val lo = cut - 24
        val hi = cut + 18
        val curve = IntArray(256) { v ->
            val t = ((v - lo).toDouble() / (hi - lo)).coerceIn(0.0, 1.0)
            (ink + (255 - ink) * t).roundToInt()
        }
        rows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) px[i] = OPAQUE or curve[y[i].toInt() and 255] * 0x010101
        }
    }

    /** Brightness with paper levelled to about 255 everywhere. */
    fun evenGray(px: IntArray, w: Int, h: Int): ByteArray {
        val light = Lighting.of(px, w, h)
        val out = ByteArray(w * h)
        rows(h) { y0, y1 ->
            val row = light.Row()
            for (y in y0 until y1) {
                row.seek(y)
                var i = y * w
                for (x in 0 until w) {
                    row.at(x)
                    val p = px[i]
                    val r = min(255, (p shr 16 and 255) * row.gainR shr 12)
                    val g = min(255, (p shr 8 and 255) * row.gainG shr 12)
                    val b = min(255, (p and 255) * row.gainB shr 12)
                    out[i++] = ((77 * r + 150 * g + 29 * b) shr 8).toByte()
                }
            }
        }
        return out
    }

    /**
     * Where to cut between ink and paper: the average level found on stroke edges. Unlike a split
     * of the whole histogram this does not shift when a page also holds a large dark photo.
     */
    private fun inkThreshold(y: ByteArray, w: Int, h: Int): Int {
        if (w < 8 || h < 8) return 165
        val stride = max(1, kotlin.math.sqrt(w.toDouble() * h / 700_000).toInt())
        var sum = 0.0
        var weight = 0.0
        var yy = 2
        while (yy < h - 2) {
            var x = 2
            while (x < w - 2) {
                val i = yy * w + x
                val gx = abs((y[i + 1].toInt() and 255) - (y[i - 1].toInt() and 255))
                val gy = abs((y[i + w].toInt() and 255) - (y[i - w].toInt() and 255))
                val m = max(gx, gy)
                if (m > 26) {
                    sum += m.toDouble() * (y[i].toInt() and 255)
                    weight += m
                }
                x += stride
            }
            yy += stride
        }
        if (weight < 2000) return 165
        return (sum / weight + 12).roundToInt().coerceIn(128, 212)
    }

    /** Light 3x3 smoothing that takes sensor grain out before a hard cut. */
    private fun soften(src: ByteArray, w: Int, h: Int): ByteArray {
        if (min(w, h) < 500) return src
        val out = src.copyOf()
        rows(h) { y0, y1 ->
            for (y in max(1, y0) until min(h - 1, y1)) for (x in 1 until w - 1) {
                val i = y * w + x
                fun v(j: Int) = src[j].toInt() and 255
                out[i] = ((v(i - w - 1) + v(i - w + 1) + v(i + w - 1) + v(i + w + 1) +
                    2 * (v(i - w) + v(i + w) + v(i - 1) + v(i + 1)) + 4 * v(i)) shr 4).toByte()
            }
        }
        return out
    }

    private fun tune(px: IntArray, w: Int, h: Int, t: Tuning) {
        if (t.sharpness != 0f) sharpen(px, w, h, t.sharpness)
        if (t.brightness == 0f && t.contrast == 0f) return
        val slope = if (t.contrast >= 0) 1f + t.contrast * 1.4f else 1f + t.contrast * 0.7f
        val curve = IntArray(256) { v -> clamp(((v - 128) * slope + 128 + t.brightness * 90).roundToInt()) }
        rows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val p = px[i]
                px[i] = OPAQUE or (curve[p shr 16 and 255] shl 16) or (curve[p shr 8 and 255] shl 8) or curve[p and 255]
            }
        }
    }

    /** Positive amounts sharpen, negative amounts soften. Works on brightness so colours do not fringe. */
    private fun sharpen(px: IntArray, w: Int, h: Int, amount: Float) {
        if (w < 3 || h < 3) return
        val y = ByteArray(w * h)
        rows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val p = px[i]
                y[i] = ((77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255)) shr 8).toByte()
            }
        }
        val k = if (amount > 0) amount * 1.6f else amount * 0.9f
        rows(h) { y0, y1 ->
            for (yy in max(1, y0) until min(h - 1, y1)) {
                for (x in 1 until w - 1) {
                    val i = yy * w + x
                    fun v(j: Int) = y[j].toInt() and 255
                    val c = v(i)
                    val around = (v(i - w - 1) + v(i - w + 1) + v(i + w - 1) + v(i + w + 1) +
                        2 * (v(i - w) + v(i + w) + v(i - 1) + v(i + 1)) + 4 * c) shr 4
                    val d = ((c - around) * k).roundToInt()
                    if (d == 0) continue
                    val p = px[i]
                    px[i] = OPAQUE or (clamp((p shr 16 and 255) + d) shl 16) or
                        (clamp((p shr 8 and 255) + d) shl 8) or clamp((p and 255) + d)
                }
            }
        }
    }

    // ---- lifting things off the page -------------------------------------------------------

    /**
     * Marks every pixel written in the given ink colour. Colour is averaged over a stroke's width
     * first, because the rims of plain black print carry random colour of their own.
     */
    fun inkMask(px: IntArray, w: Int, h: Int, ink: InkColor, strength: Float): BooleanArray {
        val light = Lighting.of(px, w, h)
        val rg = ShortArray(w * h) // red minus green
        val bg = ShortArray(w * h) // blue minus green
        val dark = ShortArray(w * h) // how much ink there is at all
        rows(h) { y0, y1 ->
            val row = light.Row()
            for (y in y0 until y1) {
                row.seek(y)
                var i = y * w
                for (x in 0 until w) {
                    row.at(x)
                    val p = px[i]
                    val r = min(255, (p shr 16 and 255) * row.gainR shr 12)
                    val g = min(255, (p shr 8 and 255) * row.gainG shr 12)
                    val b = min(255, (p and 255) * row.gainB shr 12)
                    rg[i] = (r - g).toShort()
                    bg[i] = (b - g).toShort()
                    dark[i] = (255 - ((77 * r + 150 * g + 29 * b) shr 8)).toShort()
                    i++
                }
            }
        }
        val radius = max(1, min(w, h) / 800)
        val spare = ShortArray(w * h)
        for (one in arrayOf(rg, bg, dark)) average(one, spare, w, h, radius)
        // A stronger setting accepts paler ink.
        val need = (46 - 32 * strength.coerceIn(0f, 1f)).roundToInt()
        // Black print has little colour for its darkness; coloured ink has a lot.
        val purity = (52 - 28 * strength.coerceIn(0f, 1f)).roundToInt()
        val mask = BooleanArray(w * h)
        rows(h) { y0, y1 ->
            for (i in y0 * w until y1 * w) {
                val r = rg[i].toInt()
                val b = bg[i].toInt()
                val spread = max(0, max(r, b)) - min(0, min(r, b))
                if (spread < need || spread * 100 < dark[i] * purity) continue
                mask[i] = when (ink) {
                    InkColor.ANY -> true
                    InkColor.BLUE -> b > 0 && b - r > need * 2 / 3
                    InkColor.RED -> r > 0 && r - b > need / 2 && r > need / 2
                    InkColor.GREEN -> r < -need / 4 && b < need / 4
                }
            }
        }
        return keepStrokes(mask, w, h)
    }

    /**
     * Drops specks. Pen strokes hang together in long pieces, while stray colour on the rims of
     * black letters comes in crumbs; a crumb is kept only when it sits right beside a stroke.
     */
    private fun keepStrokes(mask: BooleanArray, w: Int, h: Int): BooleanArray {
        val smallest = max(12, w * h / 24_000)
        val big = BooleanArray(mask.size)
        val seen = BooleanArray(mask.size)
        var stack = IntArray(4096)
        var piece = IntArray(4096)
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var top = 0
            var size = 0
            stack[top++] = start
            seen[start] = true
            while (top > 0) {
                val i = stack[--top]
                if (size < smallest) {
                    if (size == piece.size) piece = piece.copyOf(size * 2)
                    piece[size] = i
                } else {
                    big[i] = true
                }
                size++
                val x = i % w
                val y = i / w
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val j = ny * w + nx
                    if (!mask[j] || seen[j]) continue
                    seen[j] = true
                    if (top == stack.size) stack = stack.copyOf(top * 2)
                    stack[top++] = j
                }
            }
            if (size >= smallest) for (k in 0 until smallest) big[piece[k]] = true
        }
        val near = grow(big, w, h, max(3, min(w, h) / 160))
        return BooleanArray(mask.size) { mask[it] && near[it] }
    }

    /** Replaces every value by the average around it. */
    private fun average(v: ShortArray, spare: ShortArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        rows(h) { y0, y1 ->
            for (y in y0 until y1) {
                var sum = 0
                for (q in -r..r) sum += v[y * w + q.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    spare[y * w + x] = (sum / n).toShort()
                    sum += v[y * w + min(w - 1, x + r + 1)] - v[y * w + max(0, x - r)]
                }
            }
        }
        rows(w) { x0, x1 ->
            for (x in x0 until x1) {
                var sum = 0
                for (q in -r..r) sum += spare[q.coerceIn(0, h - 1) * w + x]
                for (y in 0 until h) {
                    v[y * w + x] = (sum / n).toShort()
                    sum += spare[min(h - 1, y + r + 1) * w + x] - spare[max(0, y - r) * w + x]
                }
            }
        }
    }

    /** Grows a mask so the soft rim of each stroke is covered too. */
    fun grow(mask: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        if (r <= 0) return mask
        val a = BooleanArray(mask.size)
        val b = BooleanArray(mask.size)
        rows(h) { y0, y1 ->
            for (y in y0 until y1) {
                var last = -100_000
                for (x in 0 until w) {
                    if (mask[y * w + x]) last = x
                    if (x - last <= r) a[y * w + x] = true
                }
                last = 100_000
                for (x in w - 1 downTo 0) {
                    if (mask[y * w + x]) last = x
                    if (last - x <= r) a[y * w + x] = true
                }
            }
        }
        rows(w) { x0, x1 ->
            for (x in x0 until x1) {
                var last = -100_000
                for (y in 0 until h) {
                    if (a[y * w + x]) last = y
                    if (y - last <= r) b[y * w + x] = true
                }
                last = 100_000
                for (y in h - 1 downTo 0) {
                    if (a[y * w + x]) last = y
                    if (last - y <= r) b[y * w + x] = true
                }
            }
        }
        return b
    }

    /**
     * One of the ever coarser copies [fill] works with: colour, and how much of it is known. It stands
     * outside of the function on purpose. Inside, the compiler takes the w and h of the picture for
     * those of the copy, and every small copy would be as large as the page.
     */
    private class Level(val w: Int, val h: Int) {
        val r = FloatArray(w * h)
        val g = FloatArray(w * h)
        val b = FloatArray(w * h)
        val known = FloatArray(w * h)

        fun put(i: Int, red: Float, green: Float, blue: Float, weight: Float) {
            if (weight <= 0f) return
            r[i] = red / weight
            g[i] = green / weight
            b[i] = blue / weight
            known[i] = min(1f, weight)
        }

        /** The colour at a point of the next finer size, mixed from the four points around it. */
        fun around(x: Int, y: Int, out: FloatArray) {
            val cx = ((x - 0.5f) / 2f).coerceIn(0f, (w - 1).toFloat())
            val cy = ((y - 0.5f) / 2f).coerceIn(0f, (h - 1).toFloat())
            val ix = min(cx.toInt(), max(0, w - 2))
            val iy = min(cy.toInt(), max(0, h - 2))
            val fx = cx - ix
            val fy = cy - iy
            val a = iy * w + ix
            val right = a + min(1, w - 1 - ix)
            val below = a + w * min(1, h - 1 - iy)
            val corner = below + right - a
            fun mix(v: FloatArray) = (v[a] * (1 - fx) + v[right] * fx) * (1 - fy) + (v[below] * (1 - fx) + v[corner] * fx) * fy
            out[0] = mix(r)
            out[1] = mix(g)
            out[2] = mix(b)
        }
    }

    /**
     * Fills the masked area from its surroundings: averages what is known at ever coarser sizes,
     * then carries that back down. Smooth paper comes back smooth, gradients stay gradients. Letters
     * and lines that touch the area hardly count, so they are not smeared into it.
     */
    fun fill(px: IntArray, w: Int, h: Int, mask: BooleanArray) {
        var x0 = w
        var y0 = h
        var x1 = -1
        var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
            if (x < x0) x0 = x
            if (x > x1) x1 = x
            if (y < y0) y0 = y
            if (y > y1) y1 = y
        }
        if (x1 < 0) return
        val pad = 24
        val left = max(0, x0 - pad)
        val top = max(0, y0 - pad)
        val bw = min(w - 1, x1 + pad) - left + 1
        val bh = min(h - 1, y1 + pad) - top + 1
        val paper = commonLight(bw, bh) { x, y -> ((y + top) * w + x + left).let { if (mask[it]) -1 else light(px[it]) } }

        // The first copy has half the size. One in full size would take more memory than some phones have.
        val levels = ArrayList<Level>()
        val half = Level((bw + 1) / 2, (bh + 1) / 2)
        rows(half.h) { from, to ->
            for (y in from until to) for (x in 0 until half.w) {
                var r = 0f
                var g = 0f
                var b = 0f
                var sum = 0f
                for (sy in 2 * y..min(2 * y + 1, bh - 1)) for (sx in 2 * x..min(2 * x + 1, bw - 1)) {
                    val s = (sy + top) * w + sx + left
                    if (mask[s]) continue
                    val p = px[s]
                    val k = if (abs(light(p) - paper.at(sx, sy)) < 22) 1f else 0.0004f
                    r += (p shr 16 and 255) * k
                    g += (p shr 8 and 255) * k
                    b += (p and 255) * k
                    sum += k
                }
                half.put(y * half.w + x, r, g, b, sum)
            }
        }
        levels += half
        while (levels.last().let { it.w > 1 || it.h > 1 }) {
            val fine = levels.last()
            val next = Level((fine.w + 1) / 2, (fine.h + 1) / 2)
            rows(next.h) { from, to ->
                for (y in from until to) for (x in 0 until next.w) {
                    var r = 0f
                    var g = 0f
                    var b = 0f
                    var sum = 0f
                    for (sy in 2 * y..min(2 * y + 1, fine.h - 1)) for (sx in 2 * x..min(2 * x + 1, fine.w - 1)) {
                        val i = sy * fine.w + sx
                        val k = fine.known[i]
                        r += fine.r[i] * k
                        g += fine.g[i] * k
                        b += fine.b[i] * k
                        sum += k
                    }
                    next.put(y * next.w + x, r, g, b, sum)
                }
            }
            levels += next
        }
        for (l in levels.size - 2 downTo 0) {
            val fine = levels[l]
            val coarse = levels[l + 1]
            rows(fine.h) { from, to ->
                val c = FloatArray(3)
                for (y in from until to) for (x in 0 until fine.w) {
                    val i = y * fine.w + x
                    val known = fine.known[i]
                    if (known >= 1f) continue
                    coarse.around(x, y, c)
                    fine.r[i] = fine.r[i] * known + c[0] * (1 - known)
                    fine.g[i] = fine.g[i] * known + c[1] * (1 - known)
                    fine.b[i] = fine.b[i] * known + c[2] * (1 - known)
                }
            }
        }
        rows(bh) { from, to ->
            val c = FloatArray(3)
            for (y in from until to) for (x in 0 until bw) {
                val s = (y + top) * w + x + left
                if (!mask[s]) continue
                half.around(x, y, c)
                px[s] = OPAQUE or (clamp(c[0].roundToInt()) shl 16) or (clamp(c[1].roundToInt()) shl 8) or clamp(c[2].roundToInt())
            }
        }
    }

    // ---- helpers -------------------------------------------------------------------------

    private const val OPAQUE = 0xFF shl 24

    private fun light(p: Int) = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8

    /** Brightness at a point. A plain lambda would turn each of the millions of numbers into an object. */
    private fun interface Brightness {
        fun at(x: Int, y: Int): Int
    }

    /**
     * The brightness that most points around a place have, which on a page is that of the paper.
     * [seen] gives the brightness of a point, or -1 where it is not known.
     */
    private fun commonLight(w: Int, h: Int, seen: Brightness): Brightness {
        val size = 32
        val cols = (w + size - 1) / size
        val rows = (h + size - 1) / size
        val counts = Array(cols * rows) { IntArray(64) }
        for (y in 0 until h) for (x in 0 until w) {
            val v = seen.at(x, y)
            if (v >= 0) counts[y / size * cols + x / size][v shr 2]++
        }
        fun middle(tx: Int, ty: Int, reach: Int): Int {
            val sum = IntArray(64)
            for (r in max(0, ty - reach)..min(rows - 1, ty + reach)) for (c in max(0, tx - reach)..min(cols - 1, tx + reach)) {
                val one = counts[r * cols + c]
                for (i in 0..63) sum[i] += one[i]
            }
            val all = sum.sum()
            if (all < 200 && reach < max(cols, rows)) return middle(tx, ty, reach * 2)
            var passed = 0
            for (i in 0..63) {
                passed += sum[i]
                if (passed * 2 >= all) return i * 4 + 2
            }
            return 128
        }
        val found = IntArray(cols * rows) { middle(it % cols, it / cols, 1) }
        return Brightness { x, y -> found[y / size * cols + x / size] }
    }

    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v

    /** Splits [n] rows over the processor's cores and waits for all of them. */
    internal fun rows(n: Int, body: (Int, Int) -> Unit) {
        if (cores == 1 || n < 64) {
            body(0, n)
            return
        }
        val tasks = (0 until cores).map { c ->
            Callable { body(n * c / cores, n * (c + 1) / cores) }
        }
        pool.invokeAll(tasks).forEach { it.get() }
    }

    /** Coarse map of blank-paper brightness for each colour channel. */
    internal class Lighting private constructor(
        private val w: Int,
        private val h: Int,
        private val gw: Int,
        private val gh: Int,
        private val r: FloatArray,
        private val g: FloatArray,
        private val b: FloatArray,
    ) {
        /** Reads the map along one row of the full-size picture. Gains are 12-bit fixed point. */
        inner class Row {
            var gainR = 0
            var gainG = 0
            var gainB = 0
            private val lr = FloatArray(gw)
            private val lg = FloatArray(gw)
            private val lb = FloatArray(gw)
            private val sx = gw.toFloat() / w

            fun seek(y: Int) {
                val fy = ((y + 0.5f) * gh / h - 0.5f).coerceIn(0f, (gh - 1).toFloat())
                val y0 = fy.toInt()
                val y1 = min(gh - 1, y0 + 1)
                val t = fy - y0
                for (x in 0 until gw) {
                    lr[x] = r[y0 * gw + x] * (1 - t) + r[y1 * gw + x] * t
                    lg[x] = g[y0 * gw + x] * (1 - t) + g[y1 * gw + x] * t
                    lb[x] = b[y0 * gw + x] * (1 - t) + b[y1 * gw + x] * t
                }
            }

            fun at(x: Int) {
                val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (gw - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = min(gw - 1, x0 + 1)
                val t = fx - x0
                gainR = (SCALE / (lr[x0] + (lr[x1] - lr[x0]) * t)).toInt()
                gainG = (SCALE / (lg[x0] + (lg[x1] - lg[x0]) * t)).toInt()
                gainB = (SCALE / (lb[x0] + (lb[x1] - lb[x0]) * t)).toInt()
            }
        }

        companion object {
            private const val SCALE = 250f * 4096f

            /** @param keepTint level brightness only, leaving the paper's own colour as it is */
            fun of(px: IntArray, w: Int, h: Int, keepTint: Boolean = false): Lighting {
                val longest = max(w, h)
                val cells = 120
                val gw = max(2, min(w, (w.toLong() * cells / longest).toInt()))
                val gh = max(2, min(h, (h.toLong() * cells / longest).toInt()))
                val out = Array(3) { FloatArray(gw * gh) }

                // Each cell takes a bright percentile, which is paper as long as some shows through.
                rows(gh) { g0, g1 ->
                    val hist = Array(3) { IntArray(256) }
                    for (gy in g0 until g1) {
                        val y0 = (gy.toLong() * h / gh).toInt()
                        val y1 = max(y0 + 1, ((gy + 1L) * h / gh).toInt())
                        val stepY = max(1, (y1 - y0) / 12)
                        for (gx in 0 until gw) {
                            val x0 = (gx.toLong() * w / gw).toInt()
                            val x1 = max(x0 + 1, ((gx + 1L) * w / gw).toInt())
                            val stepX = max(1, (x1 - x0) / 12)
                            hist.forEach { it.fill(0) }
                            var n = 0
                            var y = y0
                            while (y < y1) {
                                var i = y * w + x0
                                val end = y * w + x1
                                while (i < end) {
                                    val p = px[i]
                                    hist[0][p shr 16 and 255]++
                                    hist[1][p shr 8 and 255]++
                                    hist[2][p and 255]++
                                    n++
                                    i += stepX
                                }
                                y += stepY
                            }
                            for (q in 0..2) {
                                var left = max(1, n / 8)
                                var v = 255
                                while (v > 0) {
                                    left -= hist[q][v]
                                    if (left <= 0) break
                                    v--
                                }
                                out[q][gy * gw + gx] = v.toFloat()
                            }
                        }
                    }
                }

                val n = gw * gh
                val top = FloatArray(n) { max(1f, max(out[0][it], max(out[1][it], out[2][it]))) }
                // How bright paper is overall: the level most of the bright cells share.
                val paper = max(40f, top.copyOf().also { it.sort() }[(n * 0.80f).toInt()])

                // The paper's own tint under this light, taken from the bright cells.
                val tint = FloatArray(3) { q ->
                    val v = FloatArray(n) { if (top[it] >= paper * 0.88f) out[q][it] / top[it] else -1f }.filter { it >= 0f }.sorted()
                    if (v.isEmpty()) 1f else v[v.size / 2]
                }
                fun offTint(i: Int): Float {
                    var d = 0f
                    for (q in 0..2) d = max(d, abs(out[q][i] / top[i] - tint[q]))
                    return d
                }

                // Start from cells that are surely blank paper and walk outwards while brightness
                // changes gently. Shadows fade in and are followed; photos and coloured banners
                // begin abruptly or are tinted, so the walk stops at them.
                val known = BooleanArray(n)
                val queue = IntArray(n)
                var tail = 0
                for (i in 0 until n) if (top[i] >= paper * 0.88f && offTint(i) < 0.12f) {
                    known[i] = true
                    queue[tail++] = i
                }
                var head = 0
                while (head < tail) {
                    val i = queue[head++]
                    val x = i % gw
                    val y = i / gw
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until gw || ny !in 0 until gh) continue
                        val j = ny * gw + nx
                        if (known[j]) continue
                        val ratio = top[j] / top[i]
                        if (ratio < 0.76f || ratio > 1.32f || top[j] < paper * 0.20f || offTint(j) > 0.13f) continue
                        known[j] = true
                        queue[tail++] = j
                    }
                }

                val maps = if (tail < n * 0.06f) {
                    // Hardly any paper in sight (a photo, a dark cover): one even level for all.
                    Array(3) { FloatArray(n) { paper } }
                } else {
                    Array(3) { q -> box(box(spread(out[q], known, gw, gh), gw, gh, 1), gw, gh, 1) }
                }
                if (keepTint) {
                    val level = FloatArray(n) { max(maps[0][it], max(maps[1][it], maps[2][it])) }
                    return Lighting(w, h, gw, gh, level, level, level)
                }
                return Lighting(w, h, gw, gh, maps[0], maps[1], maps[2])
            }

            /** Carries known cells into the unknown ones, nearest surroundings first. */
            private fun spread(v: FloatArray, known: BooleanArray, w: Int, h: Int): FloatArray {
                class Level(val w: Int, val h: Int, val v: FloatArray, val k: FloatArray)

                val levels = arrayListOf(
                    Level(w, h, FloatArray(w * h) { if (known[it]) v[it] else 0f }, FloatArray(w * h) { if (known[it]) 1f else 0f }),
                )
                while (levels.last().w > 1 || levels.last().h > 1) {
                    val f = levels.last()
                    val c = Level((f.w + 1) / 2, (f.h + 1) / 2, FloatArray(((f.w + 1) / 2) * ((f.h + 1) / 2)), FloatArray(((f.w + 1) / 2) * ((f.h + 1) / 2)))
                    for (y in 0 until f.h) for (x in 0 until f.w) {
                        val i = y * f.w + x
                        val j = (y / 2) * c.w + x / 2
                        c.v[j] += f.v[i] * f.k[i]
                        c.k[j] += f.k[i]
                    }
                    for (j in c.v.indices) if (c.k[j] > 0f) {
                        c.v[j] /= c.k[j]
                        c.k[j] = min(1f, c.k[j])
                    }
                    levels += c
                }
                for (l in levels.size - 2 downTo 0) {
                    val f = levels[l]
                    val c = levels[l + 1]
                    for (y in 0 until f.h) for (x in 0 until f.w) {
                        val i = y * f.w + x
                        if (f.k[i] >= 1f) continue
                        val up = c.v[(y / 2) * c.w + x / 2]
                        f.v[i] = f.v[i] * f.k[i] + up * (1 - f.k[i])
                        f.k[i] = 1f
                    }
                }
                return levels[0].v
            }

            private fun box(s: FloatArray, w: Int, h: Int, r: Int): FloatArray {
                val t = FloatArray(s.size)
                val o = FloatArray(s.size)
                for (y in 0 until h) for (x in 0 until w) {
                    var sum = 0f
                    for (q in x - r..x + r) sum += s[y * w + q.coerceIn(0, w - 1)]
                    t[y * w + x] = sum / (2 * r + 1)
                }
                for (y in 0 until h) for (x in 0 until w) {
                    var sum = 0f
                    for (q in y - r..y + r) sum += t[q.coerceIn(0, h - 1) * w + x]
                    o[y * w + x] = sum / (2 * r + 1)
                }
                return o
            }
        }
    }

    /** Average difference between two pictures, 0..255. Handy for tests and change checks. */
    fun meanDifference(a: IntArray, b: IntArray): Double {
        var s = 0L
        for (i in a.indices) {
            val p = a[i]
            val q = b[i]
            s += abs((p shr 16 and 255) - (q shr 16 and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) + abs((p and 255) - (q and 255))
        }
        return s / (3.0 * a.size)
    }
}
