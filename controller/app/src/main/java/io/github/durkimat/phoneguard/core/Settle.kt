package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.LocationPick.Fix
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * A GPS search does not send the first good position it hears (agreed 2026-12-01: first positions were 40 to 80 m out while claiming about 10 m, and
 * Track now settled onto the right spot). From the first one it goes on listening for at least [MIN_MS], then until the positions agree and their
 * claimed accuracy has stopped improving; the search's own time limit still ends it. The numbers are starting values, to be judged from the record
 * each search sends. Pure, tested without a phone. Low accuracy searches, Track now and Live reports do not use this.
 */
object Settle {
    const val MIN_MS = 20_000L        // listening after the first good position
    const val WINDOW_MS = 8_000L      // "the latest positions": taken within this of the newest
    private const val SPAN_MS = 5_000L // they must cover at least this long
    private const val MOMENTS = 4     // at this many different seconds (two sources can repeat one position)
    private const val NEAR_M = 10f    // always near enough to agree
    private const val LOOSE_M = 30f   // never wider than this, however rough the newest claims to be

    /** The positions taken within [WINDOW_MS] of the newest. */
    fun latest(good: List<Fix>): List<Fix> {
        val newest = good.maxOfOrNull { it.takenAt } ?: return emptyList()
        return good.filter { it.takenAt > newest - WINDOW_MS }
    }

    /** May the search stop? [good] are the positions good enough to send so far; [sinceFirstMs] is how long ago the first of them arrived. */
    fun settled(good: List<Fix>, sinceFirstMs: Long): Boolean {
        if (sinceFirstMs < MIN_MS) return false
        val last = latest(good)
        val newest = last.maxByOrNull { it.takenAt } ?: return false
        if (last.map { it.takenAt / 1000 }.distinct().size < MOMENTS) return false
        if (newest.takenAt - last.minOf { it.takenAt } < SPAN_MS) return false
        val near = newest.acc.coerceIn(NEAR_M, LOOSE_M)
        if (last.any { apart(it, newest) > near }) return false
        // still improving: the latest claim clearly better than anything before them (by more than 2 m and 15 %)
        val before = good.filter { it !in last }.minOfOrNull { it.acc } ?: return true
        val now = last.minOf { it.acc }
        return before - now <= maxOf(2f, before * 0.15f)
    }

    /** The one to send: from the latest positions only, so that an early one claiming too much is never chosen. Null when there are none. */
    fun choose(good: List<Fix>): Fix? = LocationPick.bestFresh(latest(good))

    /** Metres between two positions (flat-earth, which is plenty at these distances). */
    fun apart(a: Fix, b: Fix): Float {
        val y = Math.toRadians(b.lat - a.lat)
        val x = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
        return (sqrt(x * x + y * y) * 6_371_000.0).toFloat()
    }
}
