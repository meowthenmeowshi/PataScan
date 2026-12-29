package com.patascan.core.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Tells whether the phone is held upright or on its side, from what its gravity sensor feels.
 *
 * Pointed down at a desk, a phone hardly feels which way it is turned, and a jerk of the hand looks
 * like a tilt. So a new way of holding it counts only once it is clear and has lasted for a moment;
 * until then the last one stays.
 */
class Holding {

    enum class Way { UPRIGHT, RIGHT_SIDE_UP, LEFT_SIDE_UP }

    var way = Way.UPRIGHT
        private set

    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var last = 0L
    private var other: Way? = null
    private var since = 0L

    /** Takes one reading of the sensor, in the phone's own axes, at the time [now] in milliseconds. */
    fun feel(x: Float, y: Float, z: Float, now: Long): Way {
        // A running average keeps gravity and drops the shaking.
        val k = if (last == 0L) 1f else min(1f, (now - last).coerceAtLeast(0L) / SMOOTH_MS)
        last = now
        gx += (x - gx) * k
        gy += (y - gy) * k
        gz += (z - gz) * k

        val inScreen = hypot(gx, gy)
        val lying = inScreen < LYING * sqrt(inScreen * inScreen + gz * gz)
        val clear = when {
            lying -> null
            abs(gx) > CLEAR * abs(gy) -> if (gx > 0) Way.RIGHT_SIDE_UP else Way.LEFT_SIDE_UP
            gy > CLEAR * abs(gx) -> Way.UPRIGHT
            else -> null
        }
        when {
            clear == null || clear == way -> other = null
            clear != other -> {
                other = clear
                since = now
            }
            now - since >= STEADY_MS -> {
                way = clear
                other = null
            }
        }
        return way
    }

    private companion object {
        const val SMOOTH_MS = 250f
        const val STEADY_MS = 500L

        /** Sine of the angle from lying flat below which the direction says nothing: 30 degrees. */
        const val LYING = 0.5f
        const val CLEAR = 1.7f
    }
}
