package com.patascan.core.imaging

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A small image: brightness plus optional colour planes, every value 0..255. */
class Frame(
    val w: Int,
    val h: Int,
    val luma: IntArray,
    val cb: IntArray? = null,
    val cr: IntArray? = null,
) {
    companion object {
        /** Builds a frame from packed ARGB pixels. */
        fun fromArgb(px: IntArray, w: Int, h: Int): Frame {
            val y = IntArray(w * h)
            val cb = IntArray(w * h)
            val cr = IntArray(w * h)
            for (i in 0 until w * h) {
                val p = px[i]
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                y[i] = (77 * r + 150 * g + 29 * b) shr 8
                cb[i] = (128 + ((-43 * r - 85 * g + 128 * b) shr 8)).coerceIn(0, 255)
                cr[i] = (128 + ((128 * r - 107 * g - 21 * b) shr 8)).coerceIn(0, 255)
            }
            return Frame(w, h, y, cb, cr)
        }
    }
}

/** [quad] is in the pixel coordinates of the frame it was found in. */
class Detection(val quad: Quad, val score: Float)

/**
 * Finds the sheet of paper in a photo.
 *
 * Text is smoothed away first, then long straight edges are collected with a Hough transform.
 * Every way of closing four of those edges into a page outline is scored by how much real edge
 * lies under its sides, by how clearly the inside differs from the outside, and by size. The
 * inside/outside check is what keeps a printed table border from beating the paper itself.
 */
object QuadDetector {

    private const val THETA_BINS = 180

    /** Degrees either side of an edge pixel's own direction that it votes for; covers sensor noise. */
    private const val VOTE_SPREAD = 7

    private class Line(
        val nx: Float,
        val ny: Float,
        val rho: Float,
        val votes: Float,
        /** Prefix sums along the line, index = position + half. */
        val support: FloatArray,
        val step: FloatArray,
        val sign: FloatArray,
        val half: Int,
    ) {
        /** Position of a point along this line. */
        fun along(x: Float, y: Float) = -ny * x + nx * y

        fun mean(prefix: FloatArray, t0: Float, t1: Float): Float {
            val a = (min(t0, t1) + half).roundToInt().coerceIn(0, prefix.size - 1)
            val b = (max(t0, t1) + half).roundToInt().coerceIn(0, prefix.size - 1)
            return if (b <= a) 0f else (prefix[b] - prefix[a]) / (b - a)
        }
    }

    fun detect(frame: Frame, maxLines: Int = 18, minScore: Float = 0.48f): Detection? {
        val w = frame.w
        val h = frame.h
        if (w < 32 || h < 32) return null
        val shortSide = min(w, h)

        val textRadius = max(1, (shortSide / 80f).roundToInt())
        val luma = blur(close(frame.luma, w, h, textRadius), w, h)
        val cb = frame.cb?.let { blur(blur(close(it, w, h, 1), w, h), w, h) }
        val cr = frame.cr?.let { blur(blur(close(it, w, h, 1), w, h), w, h) }

        val edges = findEdges(luma, cb, cr, w, h)
        if (edges.count < shortSide / 2) return null
        val lines = findLines(edges, luma, cb, cr, w, h, maxLines)
        if (lines.size < 4) return null
        return bestQuad(lines, w, h)?.takeIf { it.score >= minScore }
    }

    /** Tries the same picture at several sizes and keeps the most convincing page, scaled to 0..1. */
    fun detectNormalized(frames: List<Frame>, maxLines: Int = 22): Detection? = frames
        .mapNotNull { f -> detect(f, maxLines)?.let { Detection(it.quad.scaled(1f / f.w, 1f / f.h), it.score) } }
        .maxByOrNull { it.score }

    /**
     * Sharpens corners found on a small copy by re-measuring each side on a larger one.
     * @param luma brightness of the larger copy
     */
    fun refine(quad: Quad, luma: IntArray, w: Int, h: Int, reach: Int): Quad {
        val c = quad.corners
        val fitted = arrayOfNulls<FloatArray>(4)
        val cx = c.map { it.x }.average().toFloat()
        val cy = c.map { it.y }.average().toFloat()
        for (i in 0..3) {
            val a = c[i]
            val b = c[(i + 1) % 4]
            val len = a.distanceTo(b)
            if (len < 20f) return quad
            val dx = (b.x - a.x) / len
            val dy = (b.y - a.y) / len
            // Normal pointing out of the page.
            var nx = dy
            var ny = -dx
            if ((cx - a.x) * nx + (cy - a.y) * ny > 0) {
                nx = -nx
                ny = -ny
            }
            val samples = 48
            val xs = FloatArray(samples)
            val ys = FloatArray(samples)
            val ws = FloatArray(samples)
            var n = 0
            var signSum = 0f
            val best = Array(samples) { FloatArray(3) }
            for (s in 0 until samples) {
                val t = len * (0.06f + 0.88f * s / (samples - 1))
                val px = a.x + dx * t
                val py = a.y + dy * t
                var bestMag = 0f
                var bestOff = 0f
                var bestSigned = 0f
                for (o in -reach..reach) {
                    val g = sample(luma, w, h, px + nx * (o - 1.5f), py + ny * (o - 1.5f)) -
                        sample(luma, w, h, px + nx * (o + 1.5f), py + ny * (o + 1.5f))
                    if (g.isNaN()) continue
                    val mag = abs(g) * (1f - 0.35f * abs(o) / reach)
                    if (mag > bestMag) {
                        bestMag = mag
                        bestOff = o.toFloat()
                        bestSigned = g
                    }
                }
                best[s][0] = bestMag
                best[s][1] = bestOff
                best[s][2] = bestSigned
                signSum += bestSigned
            }
            for (s in 0 until samples) {
                if (best[s][0] < 6f || best[s][2] * signSum < 0) continue
                val t = len * (0.06f + 0.88f * s / (samples - 1))
                xs[n] = a.x + dx * t + nx * best[s][1]
                ys[n] = a.y + dy * t + ny * best[s][1]
                ws[n] = min(best[s][0], 40f)
                n++
            }
            fitted[i] = if (n >= samples / 3) robustLine(xs, ys, ws, n) else lineThrough(a, b)
        }
        val out = ArrayList<Pt>(4)
        for (i in 0..3) {
            val p = cross(fitted[(i + 3) % 4]!!, fitted[i]!!) ?: return quad
            if (p.distanceTo(c[i]) > reach * 1.3f) return quad
            out += p
        }
        val refined = Quad(out[0], out[1], out[2], out[3])
        return if (refined.isConvex()) refined else quad
    }

    // ---- edges ---------------------------------------------------------------------------

    private class Edges(val count: Int, val x: IntArray, val y: IntArray, val mag: FloatArray, val theta: FloatArray)

    private fun findEdges(luma: IntArray, cb: IntArray?, cr: IntArray?, w: Int, h: Int): Edges {
        val mag = FloatArray(w * h)
        val gxs = FloatArray(w * h)
        val gys = FloatArray(w * h)
        accumulateGradient(luma, w, h, 1f, mag, gxs, gys)
        cb?.let { accumulateGradient(it, w, h, 1.7f, mag, gxs, gys) }
        cr?.let { accumulateGradient(it, w, h, 1.7f, mag, gxs, gys) }

        // Keep only ridge tops, and remember how strong they are.
        val keep = IntArray(w * h)
        var n = 0
        val hist = IntArray(512)
        val floor = 3.5f
        for (y in 2 until h - 2) {
            for (x in 2 until w - 2) {
                val i = y * w + x
                val m = mag[i]
                if (m < floor) continue
                val gx = gxs[i]
                val gy = gys[i]
                val a: Int
                if (abs(gx) > abs(gy) * 2.414f) a = 1
                else if (abs(gy) > abs(gx) * 2.414f) a = w
                else a = if (gx * gy > 0) w + 1 else w - 1
                if (m < mag[i - a] || m <= mag[i + a]) continue
                keep[n++] = i
                hist[min(511, m.toInt())]++
            }
        }
        // A page outline is at most a few image-perimeters of edge; weaker clutter is dropped.
        val budget = (w + h) * 7
        var threshold = floor
        var total = 0
        for (b in 511 downTo 0) {
            total += hist[b]
            if (total > budget) {
                threshold = max(floor, b.toFloat())
                break
            }
        }
        val ex = IntArray(n)
        val ey = IntArray(n)
        val em = FloatArray(n)
        val et = FloatArray(n)
        var c = 0
        for (k in 0 until n) {
            val i = keep[k]
            if (mag[i] < threshold) continue
            ex[c] = i % w
            ey[c] = i / w
            em[c] = mag[i]
            var t = atan2(gys[i], gxs[i])
            if (t < 0) t += PI.toFloat()
            if (t >= PI.toFloat()) t -= PI.toFloat()
            et[c] = t
            c++
        }
        return Edges(c, ex, ey, em, et)
    }

    private fun accumulateGradient(src: IntArray, w: Int, h: Int, gain: Float, mag: FloatArray, gxs: FloatArray, gys: FloatArray) {
        val k = gain / 4f
        for (y in 1 until h - 1) {
            var i = y * w + 1
            for (x in 1 until w - 1) {
                val a = src[i - w - 1]
                val b = src[i - w]
                val c = src[i - w + 1]
                val d = src[i - 1]
                val e = src[i + 1]
                val f = src[i + w - 1]
                val g = src[i + w]
                val q = src[i + w + 1]
                val gx = (c + 2 * e + q - a - 2 * d - f) * k
                val gy = (f + 2 * g + q - a - 2 * b - c) * k
                val m = sqrt(gx * gx + gy * gy)
                if (m > mag[i]) {
                    mag[i] = m
                    gxs[i] = gx
                    gys[i] = gy
                }
                i++
            }
        }
    }

    // ---- lines ---------------------------------------------------------------------------

    private fun findLines(e: Edges, luma: IntArray, cb: IntArray?, cr: IntArray?, w: Int, h: Int, maxLines: Int): List<Line> {
        val cx = w / 2f
        val cy = h / 2f
        val half = (hypot(cx, cy) + 2).toInt()
        val rhoBins = 2 * half + 1
        val acc = FloatArray(THETA_BINS * rhoBins)
        val cosT = FloatArray(THETA_BINS) { cos(it * PI / THETA_BINS).toFloat() }
        val sinT = FloatArray(THETA_BINS) { sin(it * PI / THETA_BINS).toFloat() }

        for (k in 0 until e.count) {
            val x = e.x[k] - cx
            val y = e.y[k] - cy
            // Capped so one very hard edge cannot drown a faint but long page side.
            val weight = min(e.mag[k], 30f) / 30f * 0.5f + 0.5f
            val centre = (e.theta[k] * THETA_BINS / PI).roundToInt()
            for (d in -VOTE_SPREAD..VOTE_SPREAD) {
                var t = centre + d
                if (t < 0) t += THETA_BINS else if (t >= THETA_BINS) t -= THETA_BINS
                val r = (x * cosT[t] + y * sinT[t] + half).roundToInt()
                if (r in 0 until rhoBins) acc[t * rhoBins + r] += weight * (1f - abs(d) * 0.08f)
            }
        }

        // Spread to neighbours so a line that straddles two bins still counts once, fully.
        val smooth = FloatArray(acc.size)
        for (t in 0 until THETA_BINS) {
            for (r in 1 until rhoBins - 1) {
                val i = t * rhoBins + r
                smooth[i] = acc[i] + 0.6f * (acc[i - 1] + acc[i + 1])
            }
        }

        val lines = ArrayList<Line>()
        val minVotes = min(w, h) * 0.16f
        val angleGuard = 7
        val rhoGuard = max(3, (min(w, h) * 0.018f).roundToInt())
        while (lines.size < maxLines) {
            var bestI = -1
            var best = minVotes
            for (i in smooth.indices) if (smooth[i] > best) {
                best = smooth[i]
                bestI = i
            }
            if (bestI < 0) break
            val t = bestI / rhoBins
            val r = bestI % rhoBins
            for (dt in -angleGuard..angleGuard) {
                var tt = t + dt
                var rr = r
                if (tt < 0) {
                    tt += THETA_BINS
                    rr = rhoBins - 1 - r
                } else if (tt >= THETA_BINS) {
                    tt -= THETA_BINS
                    rr = rhoBins - 1 - r
                }
                for (q in max(0, rr - rhoGuard)..min(rhoBins - 1, rr + rhoGuard)) smooth[tt * rhoBins + q] = 0f
            }
            fitLine(e, cosT[t], sinT[t], (r - half).toFloat(), best, cx, cy, half, luma, cb, cr, w, h)?.let { fitted ->
                val twin = lines.any { o ->
                    val same = o.nx * fitted.nx + o.ny * fitted.ny
                    abs(same) > 0.9985f && abs(o.rho - if (same > 0) fitted.rho else -fitted.rho) < 2f
                }
                if (!twin) lines += fitted
            }
        }
        return lines
    }

    private fun fitLine(
        e: Edges, nx0: Float, ny0: Float, rho0: Float, votes: Float,
        cx: Float, cy: Float, half: Int,
        luma: IntArray, cb: IntArray?, cr: IntArray?, w: Int, h: Int,
    ): Line? {
        var nx = nx0
        var ny = ny0
        var rho = rho0
        repeat(3) { round ->
            val tol = if (round == 0) 3.0f else 1.8f
            var sw = 0f
            var sx = 0f
            var sy = 0f
            var sxx = 0f
            var syy = 0f
            var sxy = 0f
            for (k in 0 until e.count) {
                val x = e.x[k] - cx
                val y = e.y[k] - cy
                if (abs(nx * x + ny * y - rho) > tol) continue
                if (!sameDirection(e.theta[k], nx, ny)) continue
                val m = min(e.mag[k], 30f)
                sw += m
                sx += m * x
                sy += m * y
                sxx += m * x * x
                syy += m * y * y
                sxy += m * x * y
            }
            if (sw <= 0f) return null
            val mx = sx / sw
            val my = sy / sw
            val a = sxx / sw - mx * mx
            val b = sxy / sw - mx * my
            val c = syy / sw - my * my
            val dir = 0.5f * atan2(2 * b, a - c)
            var fx = -sin(dir)
            var fy = cos(dir)
            if (fx * nx + fy * ny < 0) {
                fx = -fx
                fy = -fy
            }
            nx = fx
            ny = fy
            rho = nx * mx + ny * my
        }

        val size = 2 * half + 1
        val hit = FloatArray(size)
        for (k in 0 until e.count) {
            val x = e.x[k] - cx
            val y = e.y[k] - cy
            if (abs(nx * x + ny * y - rho) > 2f || !sameDirection(e.theta[k], nx, ny)) continue
            val t = (-ny * x + nx * y + half).roundToInt()
            for (q in max(0, t - 2)..min(size - 1, t + 2)) hit[q] = 1f
        }
        val support = FloatArray(size + 1)
        val step = FloatArray(size + 1)
        val sign = FloatArray(size + 1)
        val gap = max(3f, min(w, h) / 60f)
        for (i in 0 until size) {
            support[i + 1] = support[i] + hit[i]
            val t = (i - half).toFloat()
            val px = nx * rho - ny * t + cx
            val py = ny * rho + nx * t + cy
            val dL = difference(luma, w, h, px, py, nx * gap, ny * gap)
            var s = dL.coerceIn(-45f, 45f)
            // Colour alone can separate paper from a table of the same brightness.
            if (abs(s) < 12f) {
                val dc = max(
                    cb?.let { abs(difference(it, w, h, px, py, nx * gap, ny * gap)) } ?: 0f,
                    cr?.let { abs(difference(it, w, h, px, py, nx * gap, ny * gap)) } ?: 0f,
                ) * 1.7f
                if (dc > abs(s)) s = min(dc, 30f) * if (s < 0) -1 else 1
            }
            step[i + 1] = step[i] + s
            sign[i + 1] = sign[i] + (s / 4f).coerceIn(-1f, 1f)
        }
        return Line(nx, ny, rho, votes, support, step, sign, half)
    }

    private fun sameDirection(theta: Float, nx: Float, ny: Float): Boolean =
        abs(cos(theta) * nx + sin(theta) * ny) > 0.97f

    // ---- outlines ------------------------------------------------------------------------

    private fun bestQuad(lines: List<Line>, w: Int, h: Int): Detection? {
        val n = lines.size
        val cx = w / 2f
        val cy = h / 2f
        val ix = Array(n) { FloatArray(n) }
        val iy = Array(n) { FloatArray(n) }
        val crosses = Array(n) { BooleanArray(n) }
        val marginX = w * 0.10f
        val marginY = h * 0.10f
        for (i in 0 until n) for (j in 0 until n) {
            if (i == j) continue
            val a = lines[i]
            val b = lines[j]
            val det = a.nx * b.ny - a.ny * b.nx
            if (abs(det) < 0.60f) continue // closer than about 37 degrees: not adjacent sides
            val x = (a.rho * b.ny - b.rho * a.ny) / det
            val y = (a.nx * b.rho - b.nx * a.rho) / det
            ix[i][j] = x
            iy[i][j] = y
            crosses[i][j] = x > -cx - marginX && x < cx + marginX && y > -cy - marginY && y < cy + marginY
        }

        val frameArea = w.toFloat() * h
        val minSide = min(w, h) * 0.14f
        var bestScore = 0f
        var best: Quad? = null
        val px = FloatArray(4)
        val py = FloatArray(4)

        // a and b are opposite sides; c and d are the other two.
        for (a in 0 until n) for (b in a + 1 until n) {
            if (abs(lines[a].nx * lines[b].nx + lines[a].ny * lines[b].ny) < 0.80f) continue
            for (c in 0 until n) {
                if (c == a || c == b || !crosses[a][c] || !crosses[b][c]) continue
                for (d in c + 1 until n) {
                    if (d == a || d == b || !crosses[a][d] || !crosses[b][d]) continue
                    if (abs(lines[c].nx * lines[d].nx + lines[c].ny * lines[d].ny) < 0.80f) continue
                    // Each outline is met twice with the pairs swapped; keep one.
                    if (a > c) continue
                    px[0] = ix[a][c]; py[0] = iy[a][c]
                    px[1] = ix[a][d]; py[1] = iy[a][d]
                    px[2] = ix[b][d]; py[2] = iy[b][d]
                    px[3] = ix[b][c]; py[3] = iy[b][c]
                    val s = score(lines[a], lines[d], lines[b], lines[c], px, py, frameArea, minSide, cx, cy)
                    if (s > bestScore) {
                        bestScore = s
                        best = Quad.ordered(List(4) { Pt(px[it] + cx, py[it] + cy) })
                    }
                }
            }
        }
        return best?.let { Detection(it, bestScore) }
    }

    /** Sides in ring order: s0 joins corners 0-1, s1 joins 1-2, s2 joins 2-3, s3 joins 3-0. */
    private fun score(
        s0: Line, s1: Line, s2: Line, s3: Line,
        px: FloatArray, py: FloatArray, frameArea: Float, minSide: Float, cx: Float, cy: Float,
    ): Float {
        var area = 0f
        var turn = 0
        for (i in 0..3) {
            val j = (i + 1) and 3
            val k = (i + 2) and 3
            area += px[i] * py[j] - px[j] * py[i]
            val cr = (px[j] - px[i]) * (py[k] - py[j]) - (py[j] - py[i]) * (px[k] - px[j])
            val s = if (cr > 0) 1 else -1
            if (turn == 0) turn = s else if (turn != s) return 0f
        }
        val fraction = abs(area) / 2f / frameArea
        if (fraction < 0.055f) return 0f

        val mx = (px[0] + px[1] + px[2] + px[3]) / 4f
        val my = (py[0] + py[1] + py[2] + py[3]) / 4f
        var minCover = 1f
        var sumCover = 0f
        var sumEvidence = 0f
        var minEvidence = 1f
        val pastEnd = FloatArray(4)
        val pastStart = FloatArray(4)
        val len = FloatArray(4)
        for (i in 0..3) {
            val line = when (i) {
                0 -> s0
                1 -> s1
                2 -> s2
                else -> s3
            }
            val j = (i + 1) and 3
            val l = hypot(px[j] - px[i], py[j] - py[i])
            if (l < minSide) return 0f
            len[i] = l

            // The part of this side that is actually inside the picture.
            var t0 = line.along(px[i], py[i])
            var t1 = line.along(px[j], py[j])
            val inside = clipToFrame(line, t0, t1, cx, cy)
            t0 = inside.first
            t1 = inside.second
            val visible = abs(t1 - t0) / l
            if (visible < 0.6f) return 0f
            val cover = line.mean(line.support, t0, t1) * (0.6f + 0.4f * visible)
            if (cover < 0.30f) return 0f
            minCover = min(minCover, cover)
            sumCover += cover

            // A page side separates two different surfaces along its whole length. A printed rule
            // has the same paper on both sides, and a checked cloth keeps swapping light and dark.
            val inner = if (line.nx * mx + line.ny * my - line.rho > 0) 1f else -1f
            val step = line.mean(line.step, t0, t1) * inner
            var evidence = 0.55f * abs(line.mean(line.sign, t0, t1)) + 0.45f * min(1f, abs(step) / 20f)
            if (step < 0) evidence *= 0.85f
            sumEvidence += evidence
            minEvidence = min(minEvidence, evidence)

            // Real paper edges stop at the corners; table grids and floor tiles run on.
            val ext = max(8f, l * 0.10f)
            val dir = if (t1 >= t0) 1f else -1f
            pastEnd[i] = runOn(line, t1 + dir * 4f, t1 + dir * (4f + ext))
            pastStart[i] = runOn(line, t0 - dir * 4f, t0 - dir * (4f + ext))
        }
        // When both neighbours of a side carry on past it, that side is a line printed across the
        // page (a coloured header, a table row) and the real page is bigger.
        var clean = 1f
        for (i in 0..3) {
            val before = pastEnd[(i + 3) and 3]
            val after = pastStart[(i + 1) and 3]
            clean *= 1f - 0.05f * (before + after) / 2f - 0.42f * min(before, after)
        }
        val r1 = min(len[0], len[2]) / max(len[0], len[2])
        val r2 = min(len[1], len[3]) / max(len[1], len[3])
        if (r1 < 0.35f || r2 < 0.35f) return 0f

        // How far the corners are from right angles.
        var skew = 0f
        for (i in 0..3) {
            val j = (i + 1) and 3
            val k = (i + 3) and 3
            val ax = px[j] - px[i]
            val ay = py[j] - py[i]
            val bx = px[k] - px[i]
            val by = py[k] - py[i]
            skew = max(skew, abs(ax * bx + ay * by) / (hypot(ax, ay) * hypot(bx, by)))
        }
        if (skew > 0.76f) return 0f

        val cover = 0.55f * minCover + 0.45f * (sumCover / 4f)
        val contrast = 0.50f + 0.50f * (0.45f * sumEvidence / 4f + 0.55f * minEvidence)
        val size = 0.52f + 0.48f * sqrt(min(1f, fraction))
        val shape = (0.85f + 0.15f * (r1 + r2) / 2f) * (1f - 0.18f * skew)
        return cover * contrast * size * shape * clean / 0.80f
    }

    /** How much a side visibly continues past its corner as the border between two surfaces. */
    private fun runOn(line: Line, t0: Float, t1: Float) =
        line.mean(line.support, t0, t1) * abs(line.mean(line.sign, t0, t1))

    private fun clipToFrame(line: Line, t0: Float, t1: Float, cx: Float, cy: Float): Pair<Float, Float> {
        var lo = min(t0, t1)
        var hi = max(t0, t1)
        val ox = line.nx * line.rho
        val oy = line.ny * line.rho
        val dx = -line.ny
        val dy = line.nx
        // Two pixels at the rim carry no edge information.
        val bx = cx - 3f
        val by = cy - 3f
        if (abs(dx) > 1e-4f) {
            val a = (-bx - ox) / dx
            val b = (bx - ox) / dx
            lo = max(lo, min(a, b))
            hi = min(hi, max(a, b))
        }
        if (abs(dy) > 1e-4f) {
            val a = (-by - oy) / dy
            val b = (by - oy) / dy
            lo = max(lo, min(a, b))
            hi = min(hi, max(a, b))
        }
        if (hi < lo) hi = lo
        return if (t0 <= t1) lo to hi else hi to lo
    }

    // ---- small helpers -------------------------------------------------------------------

    private fun difference(src: IntArray, w: Int, h: Int, x: Float, y: Float, dx: Float, dy: Float): Float {
        val x1 = (x + dx).roundToInt()
        val y1 = (y + dy).roundToInt()
        val x2 = (x - dx).roundToInt()
        val y2 = (y - dy).roundToInt()
        if (x1 !in 0 until w || y1 !in 0 until h || x2 !in 0 until w || y2 !in 0 until h) return 0f
        return (src[y1 * w + x1] - src[y2 * w + x2]).toFloat()
    }

    private fun sample(src: IntArray, w: Int, h: Int, x: Float, y: Float): Float {
        if (x < 0 || y < 0 || x >= w - 1 || y >= h - 1) return Float.NaN
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fx = x - x0
        val fy = y - y0
        val i = y0 * w + x0
        val a = src[i] + (src[i + 1] - src[i]) * fx
        val b = src[i + w] + (src[i + w + 1] - src[i + w]) * fx
        return a + (b - a) * fy
    }

    private fun lineThrough(a: Pt, b: Pt): FloatArray {
        val l = a.distanceTo(b)
        val nx = (b.y - a.y) / l
        val ny = -(b.x - a.x) / l
        return floatArrayOf(nx, ny, nx * a.x + ny * a.y)
    }

    private fun robustLine(xs: FloatArray, ys: FloatArray, ws: FloatArray, n: Int): FloatArray {
        val w = ws.copyOf()
        var line = floatArrayOf(1f, 0f, 0f)
        repeat(6) {
            var sw = 0f
            var sx = 0f
            var sy = 0f
            for (i in 0 until n) {
                sw += w[i]
                sx += w[i] * xs[i]
                sy += w[i] * ys[i]
            }
            val mx = sx / sw
            val my = sy / sw
            var a = 0f
            var b = 0f
            var c = 0f
            for (i in 0 until n) {
                val x = xs[i] - mx
                val y = ys[i] - my
                a += w[i] * x * x
                b += w[i] * x * y
                c += w[i] * y * y
            }
            val dir = 0.5f * atan2(2 * b, a - c)
            val nx = -sin(dir)
            val ny = cos(dir)
            line = floatArrayOf(nx, ny, nx * mx + ny * my)
            for (i in 0 until n) {
                val d = abs(nx * xs[i] + ny * ys[i] - line[2])
                w[i] = ws[i] / (1f + (d / 1.5f) * (d / 1.5f))
            }
        }
        return line
    }

    private fun cross(a: FloatArray, b: FloatArray): Pt? {
        val det = a[0] * b[1] - a[1] * b[0]
        if (abs(det) < 0.05f) return null
        return Pt((a[2] * b[1] - b[2] * a[1]) / det, (a[0] * b[2] - b[0] * a[2]) / det)
    }

    /** Brightest-then-darkest filter: thin dark strokes such as text disappear, large shapes stay. */
    private fun close(src: IntArray, w: Int, h: Int, r: Int): IntArray =
        extreme(extreme(src, w, h, r, true), w, h, r, false)

    private fun extreme(src: IntArray, w: Int, h: Int, r: Int, takeMax: Boolean): IntArray {
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) {
                var v = src[o + x]
                for (q in max(0, x - r)..min(w - 1, x + r)) {
                    val s = src[o + q]
                    if (if (takeMax) s > v else s < v) v = s
                }
                tmp[o + x] = v
            }
        }
        for (y in 0 until h) {
            val y0 = max(0, y - r)
            val y1 = min(h - 1, y + r)
            for (x in 0 until w) {
                var v = tmp[y * w + x]
                var q = y0 * w + x
                for (yy in y0..y1) {
                    val s = tmp[q]
                    if (if (takeMax) s > v else s < v) v = s
                    q += w
                }
                out[y * w + x] = v
            }
        }
        return out
    }

    private fun blur(src: IntArray, w: Int, h: Int): IntArray {
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) {
                val a = src[o + max(0, x - 2)]
                val b = src[o + max(0, x - 1)]
                val c = src[o + x]
                val d = src[o + min(w - 1, x + 1)]
                val e = src[o + min(w - 1, x + 2)]
                tmp[o + x] = a + 4 * b + 6 * c + 4 * d + e
            }
        }
        for (y in 0 until h) {
            val y0 = max(0, y - 2) * w
            val y1 = max(0, y - 1) * w
            val y2 = y * w
            val y3 = min(h - 1, y + 1) * w
            val y4 = min(h - 1, y + 2) * w
            for (x in 0 until w) {
                out[y2 + x] = (tmp[y0 + x] + 4 * tmp[y1 + x] + 6 * tmp[y2 + x] + 4 * tmp[y3 + x] + tmp[y4 + x] + 128) shr 8
            }
        }
        return out
    }
}
