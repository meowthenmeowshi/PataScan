package com.patascan.core.imaging

/**
 * Follows the page outline from one camera frame to the next: smooths out jitter, bridges frames
 * in which the page was missed, and tells when the phone is held still enough to take the photo.
 */
class QuadTracker {

    /** [progress] runs 0..1 while the page is being held still; [still] means "take it now". */
    class View(val quad: Quad?, val progress: Float, val still: Boolean)

    private class Seen(val quad: Quad, val at: Long)

    private var shown: Quad? = null
    private var candidate: Quad? = null
    private var lastSeen = 0L
    private val recent = ArrayDeque<Seen>()

    /** The outline of the page that was just taken; it must move or vanish before the next shot. */
    private var taken: Quad? = null

    /** @param found corners 0..1, or null when this frame shows no page */
    fun update(found: Quad?, now: Long): View {
        if (found == null) {
            if (now - lastSeen > HOLD_MS) {
                shown = null
                candidate = null
                recent.clear()
                if (now - lastSeen > GONE_MS) taken = null
            }
            return View(shown, 0f, false)
        }
        val before = shown
        val next = when {
            before != null && before.meanCornerDistance(found) < NEAR -> blend(before, found, 0.55f)
            // Something new has to show up twice before the outline jumps there.
            candidate?.let { it.meanCornerDistance(found) < NEAR } == true -> found
            else -> null
        }
        candidate = found
        lastSeen = now
        if (next == null) {
            recent.clear()
            return View(before, 0f, false)
        }
        shown = next
        recent.addLast(Seen(found, now))
        // A slow phone looks less often than the window is long, so the last few sightings always count.
        while (recent.size > FEW && now - recent.first().at > WINDOW_MS) recent.removeFirst()

        taken?.let { if (it.meanCornerDistance(next) > MOVED) taken = null }
        if (taken != null || next.area() < MIN_AREA) return View(next, 0f, false)

        // Walk back over the time in which every sighting stayed close to the latest one.
        var since = now
        for (s in recent.reversed()) {
            if (s.quad.corners.zip(found.corners).any { (a, b) -> a.distanceTo(b) > JITTER }) break
            since = s.at
        }
        val progress = ((now - since).toFloat() / STILL_MS).coerceIn(0f, 1f)
        return View(next, progress, progress >= 1f)
    }

    /** Call after a photo was taken, so that the same page is not taken again by itself. */
    fun captured() {
        taken = shown
        recent.clear()
    }

    private fun blend(a: Quad, b: Quad, k: Float): Quad {
        fun mix(p: Pt, q: Pt) = Pt(p.x + (q.x - p.x) * k, p.y + (q.y - p.y) * k)
        return Quad(mix(a.tl, b.tl), mix(a.tr, b.tr), mix(a.br, b.br), mix(a.bl, b.bl))
    }

    private companion object {
        const val NEAR = 0.07f
        const val MOVED = 0.09f
        const val JITTER = 0.018f
        const val MIN_AREA = 0.14f
        const val HOLD_MS = 350L
        const val GONE_MS = 600L
        const val WINDOW_MS = 1400L
        const val FEW = 3
        const val STILL_MS = 850L
    }
}
