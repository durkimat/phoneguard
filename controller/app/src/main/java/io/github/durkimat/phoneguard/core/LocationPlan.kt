package io.github.durkimat.phoneguard.core

/**
 * Whether the position reporter must set itself up again. What is saved says what was *asked for*; it does not prove the timer (or,
 * for live reports, the listener) is still there: a restart of the phone clears timers, and the end of the app's process ends a
 * listener. A mode that stays the same for weeks (a forced mode) gives no other occasion to put them back. Pure, so it is tested.
 */
object LocationPlan {
    data class Saved(val key: String?, val boot: Int, val dueAt: Long, val app: String = "")

    fun key(mode: String, everyMin: Int) = "$mode/$everyMin"

    /** [boot] counts the phone's restarts; [listening] says whether this process is listening for live positions. */
    fun mustSetUp(saved: Saved, mode: String, everyMin: Int, boot: Int, now: Long, listening: Boolean, app: String = saved.app): Boolean {
        if (saved.key != key(mode, everyMin)) return true
        if (mode == "off") return false
        if (saved.app != app) return true // the app was updated: start reporting again at once, with whatever the new version does differently
        if (everyMin == 0) return !listening
        if (saved.boot != boot) return true
        // the next report is long overdue, or so far off that the clock must have been moved: the chain of timers has stopped
        return now - saved.dueAt > overdueAfter(everyMin) || saved.dueAt - now > (everyMin + SLACK_MIN) * 60_000L
    }

    /** How late a report may be before the timer is taken to be gone. A sleeping phone holds timers back for a while. */
    fun overdueAfter(everyMin: Int): Long = maxOf(everyMin * 2, SLACK_MIN * 2) * 60_000L

    private const val SLACK_MIN = 15
}
