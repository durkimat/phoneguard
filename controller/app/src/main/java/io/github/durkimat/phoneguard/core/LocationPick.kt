package io.github.durkimat.phoneguard.core

/**
 * Which position a report sends, and what it says when there is none (agreed 2026-11-30: "GPS" means the best available, GPS preferred, and every
 * attempt tells the parent what happened). Pure, tested without a phone.
 */
object LocationPick {
    /** A position as one of Android's sources gave it: [takenAt] is when it was taken (not when it was sent). */
    data class Fix(val provider: String, val takenAt: Long, val acc: Float, val lat: Double, val lon: Double)

    const val GPS = "gps"; const val NETWORK = "network"; const val FUSED = "fused"

    /** How long a search lasts: GPS needs long enough to find satellites from cold; the low accuracy sources answer quickly or not at all. */
    fun searchMs(mode: String): Long = if (mode == GPS) 90_000L else 30_000L

    /** The sources asked in a mode. Low accuracy never asks GPS; "fused" is Android's combined source, asked only where the phone has it. */
    fun sources(mode: String): List<String> = if (mode == GPS) listOf(GPS, FUSED, NETWORK) else listOf(NETWORK, FUSED)

    /** Taken during this search (a few seconds before it counts), not something Android had kept from earlier. */
    fun isFresh(fix: Fix, searchStarted: Long): Boolean = fix.takenAt >= searchStarted - 30_000L

    /** Good enough to stop searching: anything from GPS itself, or any other source as close as GPS usually is. In low accuracy, any answer. */
    fun enough(mode: String, fix: Fix): Boolean = mode != GPS || fix.provider == GPS || fix.acc <= 30f

    /** The best of the positions taken during the search: GPS's own first, else the one with the smallest circle. Null when there are none. */
    fun bestFresh(fixes: List<Fix>): Fix? =
        fixes.filter { it.provider == GPS }.minByOrNull { it.acc } ?: fixes.minByOrNull { it.acc }

    /** The newest position Android had kept, for when the search found nothing: it is sent marked as old. */
    fun newestOld(fixes: List<Fix>): Fix? = fixes.maxWithOrNull(compareBy<Fix> { it.takenAt }.thenByDescending { it.acc })

    /** What the satellites were doing: [listed] in Android's list (which can include ones with no signal), [heard] with a signal, the [strongest] signal in dB-Hz, and [used] for a position. */
    data class Sky(val listed: Int = 0, val heard: Int = 0, val strongest: Int = 0, val used: Int = 0) {
        /** The best of this and another look: the most seen at any moment of a search. */
        fun with(cn0: List<Float>, usedNow: Int): Sky = Sky(maxOf(listed, cn0.size), maxOf(heard, cn0.count { it > 0f }), maxOf(strongest, Math.round(cn0.maxOrNull() ?: 0f)), maxOf(used, usedNow))
    }

    /** Why a search found nothing new, from what was possible. [states] is each source asked, "on", "off" or "absent". */
    fun reason(permitted: Boolean, switchedOn: Boolean, states: Map<String, String>): String = when {
        !permitted -> "permission"
        !switchedOn -> "off"
        states.values.none { it == "on" } -> "no_source"
        else -> "timeout"
    }
}
