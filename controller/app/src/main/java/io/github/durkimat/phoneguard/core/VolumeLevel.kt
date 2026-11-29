package io.github.durkimat.phoneguard.core

import kotlin.math.roundToInt

/**
 * How many of the volume bar's blocks are filled. Zero only when the sound is off; the lowest sound level is one block and the highest is all of them, with the
 * levels between spread evenly. (The old rule rounded up, so on a stream with seven levels the first step showed two blocks and the step below it none: no
 * one-block level.) Pure, tested without a phone.
 */
object VolumeLevel {
    /** Where a block of the bar (at most ten, fewer for a stream with fewer levels) stands for [cur] out of [max]. */
    fun position(cur: Int, max: Int): Int = Math.round(cur * minOf(max, 10) / max.toFloat())

    /** The stream level one press moves to: one press is one block on the bar, whatever the stream's own number of levels. */
    fun step(cur: Int, max: Int, up: Boolean): Int {
        val cells = minOf(max, 10)
        val to = (position(cur, max) + if (up) 1 else -1).coerceIn(0, cells)
        return Math.round(to * max / cells.toFloat())
    }

    fun blocks(cur: Int, max: Int, n: Int = 10, muted: Boolean = false): Int {
        if (muted || cur <= 0) return 0
        if (max <= 1) return n
        return (1 + (cur.coerceAtMost(max) - 1) * (n - 1).toDouble() / (max - 1)).roundToInt().coerceIn(1, n)
    }
}
