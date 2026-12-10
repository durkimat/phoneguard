package io.github.durkimat.phoneguard.core

/**
 * The one sync schedule. Each mode has a cycle; check-in runs every cycle and the other jobs every so many minutes (a multiple of the
 * cycle, worked out by the companion). All wake-ups fall on the same clock grid, so the radios come up once. Pure, so it is tested.
 */
object SyncPlan {
    /** Not sent by this companion: use what the phone did before there was a sync schedule. */
    const val UNSET = -2
    const val OFF = -1
    /** Only when asked ("Check now", or opening the screen). */
    const val ON_BUTTON = 0

    /** As the mode gives them, in minutes. [every] 0 = the companion sent no cycle. */
    data class Times(val every: Int = 0, val cal: Int = UNSET, val mail: Int = UNSET, val wa: Int = UNSET, val locManual: Boolean = false)

    private const val DEFAULT_EVERY = 15
    private const val DEFAULT_CAL = 60
    private const val DEFAULT_MAIL = 60

    fun cycle(t: Times, location: String, locEvery: Int): Int = when {
        t.every >= 5 -> t.every
        // no cycle sent, but positions are wanted more often than the usual check-in
        location != "off" && locEvery in 1 until DEFAULT_EVERY -> maxOf(5, locEvery)
        else -> DEFAULT_EVERY
    }

    fun cal(t: Times) = if (t.cal == UNSET) DEFAULT_CAL else t.cal
    fun mail(t: Times) = if (t.mail == UNSET) DEFAULT_MAIL else t.mail

    /** [policy] is the mode's WhatsApp setting: "off", "open", or the older "30"/"60". */
    fun wa(t: Times, policy: String): Int = when {
        policy == "off" -> OFF
        t.wa != UNSET -> t.wa
        else -> policy.toIntOrNull() ?: ON_BUTTON
    }

    /** The next point of the grid after [now]. */
    fun nextSlot(now: Long, cycleMin: Int): Long { val c = cycleMin * 60_000L; return (now / c + 1) * c }

    /** Whether a job wanted every [everyMin] is due on this tick. Half a cycle of slack, so a slightly early tick does not skip a turn. */
    fun due(lastRun: Long, everyMin: Int, cycleMin: Int, now: Long): Boolean =
        everyMin > 0 && (lastRun <= 0 || now < lastRun || now - lastRun >= everyMin * 60_000L - cycleMin * 30_000L)

    /** A boost mode on top of the scheduled one: whichever syncs more often. */
    fun merge(a: Times, b: Times): Times = Times(
        if (a.every == 0 && b.every == 0) 0 else minOf(a.every.takeIf { it > 0 } ?: DEFAULT_EVERY, b.every.takeIf { it > 0 } ?: DEFAULT_EVERY),
        more(a.cal, b.cal), more(a.mail, b.mail), more(a.wa, b.wa), a.locManual && b.locManual,
    )

    private fun more(a: Int, b: Int): Int = when {
        a == UNSET -> b
        b == UNSET -> a
        a > 0 && b > 0 -> minOf(a, b)
        else -> maxOf(a, b)
    }
}
