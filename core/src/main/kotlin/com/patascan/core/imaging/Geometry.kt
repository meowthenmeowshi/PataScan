package com.patascan.core.imaging

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

@Serializable
data class Pt(val x: Float, val y: Float) {
    fun distanceTo(o: Pt): Float = hypot(x - o.x, y - o.y)
}

/** Four corners in reading order: top-left, top-right, bottom-right, bottom-left. */
@Serializable
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {

    val corners: List<Pt> get() = listOf(tl, tr, br, bl)

    fun map(f: (Pt) -> Pt) = Quad(f(tl), f(tr), f(br), f(bl))

    fun scaled(sx: Float, sy: Float) = map { Pt(it.x * sx, it.y * sy) }

    fun clamped(w: Float, h: Float) = map { Pt(it.x.coerceIn(0f, w), it.y.coerceIn(0f, h)) }

    fun with(index: Int, p: Pt): Quad = when (index) {
        0 -> copy(tl = p)
        1 -> copy(tr = p)
        2 -> copy(br = p)
        else -> copy(bl = p)
    }

    fun area(): Float {
        val c = corners
        var s = 0f
        for (i in 0..3) {
            val a = c[i]
            val b = c[(i + 1) % 4]
            s += a.x * b.y - b.x * a.y
        }
        return abs(s) / 2f
    }

    /** True when the corners form a proper, non-crossing outline. */
    fun isConvex(): Boolean {
        val c = corners
        var sign = 0
        for (i in 0..3) {
            val a = c[i]
            val b = c[(i + 1) % 4]
            val d = c[(i + 2) % 4]
            val cross = (b.x - a.x) * (d.y - b.y) - (b.y - a.y) * (d.x - b.x)
            if (abs(cross) < 1e-6f) return false
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    /** The same outline (0..1) after the picture under it was turned clockwise by [quarters] of a circle. */
    fun turned(quarters: Int): Quad {
        val q = ((quarters % 4) + 4) % 4
        val moved = corners.map { p ->
            when (q) {
                0 -> p
                1 -> Pt(1f - p.y, p.x)
                2 -> Pt(1f - p.x, 1f - p.y)
                else -> Pt(p.y, 1f - p.x)
            }
        }
        // What was the top-left corner is now q places further round.
        return Quad(moved[(4 - q) % 4], moved[(5 - q) % 4], moved[(6 - q) % 4], moved[(7 - q) % 4])
    }

    /** The point of the photo that lies at [u], [v] (0..1) of the flat page. */
    fun at(u: Float, v: Float): Pt {
        // Projective map of the unit square onto the four corners.
        val dx1 = tr.x - br.x
        val dx2 = bl.x - br.x
        val dy1 = tr.y - br.y
        val dy2 = bl.y - br.y
        val sx = tl.x - tr.x + br.x - bl.x
        val sy = tl.y - tr.y + br.y - bl.y
        val det = dx1 * dy2 - dx2 * dy1
        val g = if (abs(det) < 1e-9f) 0f else (sx * dy2 - dx2 * sy) / det
        val h = if (abs(det) < 1e-9f) 0f else (dx1 * sy - sx * dy1) / det
        val k = g * u + h * v + 1f
        return Pt(
            ((tr.x - tl.x + g * tr.x) * u + (bl.x - tl.x + h * bl.x) * v + tl.x) / k,
            ((tr.y - tl.y + g * tr.y) * u + (bl.y - tl.y + h * bl.y) * v + tl.y) / k,
        )
    }

    /** Cuts the page from top to bottom at [u], as the two pages of an open book. */
    /** The same shape with a narrow strip cut off all around; [e] is the share of each side. */
    fun inset(e: Float) = Quad(at(e, e), at(1 - e, e), at(1 - e, 1 - e), at(e, 1 - e))

    fun split(u: Float): Pair<Quad, Quad> {
        val t = at(u, 0f)
        val b = at(u, 1f)
        return Quad(tl, t, b, bl) to Quad(t, tr, br, b)
    }

    fun meanCornerDistance(o: Quad): Float =
        corners.zip(o.corners).map { (a, b) -> a.distanceTo(b) }.sum() / 4f

    companion object {
        fun full(w: Float, h: Float) = Quad(Pt(0f, 0f), Pt(w, 0f), Pt(w, h), Pt(0f, h))

        /** Corners given in any rotation order, returned starting from the top-left one. */
        fun ordered(points: List<Pt>): Quad {
            require(points.size == 4)
            val cx = points.map { it.x }.average().toFloat()
            val cy = points.map { it.y }.average().toFloat()
            // Clockwise on screen (y grows downwards).
            val ring = points.sortedBy { kotlin.math.atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
            val start = ring.indices.minByOrNull { ring[it].x + ring[it].y } ?: 0
            return Quad(ring[start], ring[(start + 1) % 4], ring[(start + 2) % 4], ring[(start + 3) % 4])
        }
    }
}

/** Works out what flat size a photographed rectangle should be straightened to. */
object PageShape {

    private const val A4 = 1.4142f
    private const val LETTER = 1.2941f
    private const val CARD = 1.5858f

    /**
     * @param quad corners in image pixels
     * @param imageW full image width; the optical centre is taken as the middle of the image
     */
    fun outputSize(quad: Quad, imageW: Int, imageH: Int, maxSide: Int): Pair<Int, Int> {
        val top = quad.tl.distanceTo(quad.tr)
        val bottom = quad.bl.distanceTo(quad.br)
        val left = quad.tl.distanceTo(quad.bl)
        val right = quad.tr.distanceTo(quad.br)
        var w = max(top, bottom)
        var h = max(left, right)
        if (w < 1f || h < 1f) return 1 to 1

        val ratio = snap(perspectiveRatio(quad, imageW, imageH) ?: (w / h))
        if (w / h < ratio) w = h * ratio else h = w / ratio

        val longest = max(w, h)
        if (longest > maxSide) {
            val k = maxSide / longest
            w *= k
            h *= k
        }
        return max(1, Math.round(w)) to max(1, Math.round(h))
    }

    /** Pulls a ratio that is already very close to a common paper size onto it exactly. */
    fun snap(ratio: Float): Float {
        for (std in floatArrayOf(A4, LETTER, CARD)) {
            if (abs(ratio / std - 1f) < 0.035f) return std
            if (abs(ratio * std - 1f) < 0.035f) return 1f / std
        }
        return ratio
    }

    /**
     * True width/height of a rectangle seen in perspective (Zhang & He, whiteboard scanning).
     * Null when the view is too flat or the numbers imply an impossible lens.
     */
    fun perspectiveRatio(q: Quad, imageW: Int, imageH: Int): Float? {
        val u0 = imageW / 2.0
        val v0 = imageH / 2.0
        fun v(p: Pt) = doubleArrayOf(p.x - u0, p.y - v0, 1.0)
        val m1 = v(q.tl)
        val m2 = v(q.tr)
        val m3 = v(q.bl)
        val m4 = v(q.br)

        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0],
        )

        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

        val c14 = cross(m1, m4)
        val d2 = dot(cross(m2, m4), m3)
        val d3 = dot(cross(m3, m4), m2)
        if (abs(d2) < 1e-9 || abs(d3) < 1e-9) return null
        val k2 = dot(c14, m3) / d2
        val k3 = dot(c14, m2) / d3
        val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }
        val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }

        val flat = sqrt((n2[0] * n2[0] + n2[1] * n2[1]) / (n3[0] * n3[0] + n3[1] * n3[1]))
        val denom = n2[2] * n3[2]
        if (abs(n2[2]) < 0.02 && abs(n3[2]) < 0.02) {
            return flat.toFloat().takeIf { it.isFinite() && it in 0.1f..10f }
        }
        if (abs(denom) < 1e-7) return null
        val f2 = -(n2[0] * n3[0] + n2[1] * n3[1]) / denom
        val longest = max(imageW, imageH).toDouble()
        if (!f2.isFinite() || f2 < (0.45 * longest) * (0.45 * longest) || f2 > (4.0 * longest) * (4.0 * longest)) return null
        val a = (n2[0] * n2[0] + n2[1] * n2[1]) / f2 + n2[2] * n2[2]
        val b = (n3[0] * n3[0] + n3[1] * n3[1]) / f2 + n3[2] * n3[2]
        if (b <= 0 || a <= 0) return null
        return sqrt(a / b).toFloat().takeIf { it.isFinite() && it in 0.1f..10f }
    }
}
