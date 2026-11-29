package io.github.durkimat.phoneguard.core

/**
 * When a phone in use asks the companion "anything new?" (docs/check-in.md). Only while someone is using it and there is a network, so
 * nothing is woken for it; the ordinary check-in every quarter of an hour goes on as before.
 */
object CheckPlan {
    const val EVERY_MS = 60_000L
    /** Straight after unlocking, unless something has just asked. */
    const val SOON_AFTER_MS = 20_000L
    const val SLOWEST_MS = 15 * 60_000L

    /** [knowsChanges]: the companion's last check-in reply carried its change number (an older companion has no quick check). */
    fun wanted(inUse: Boolean, paired: Boolean, knowsChanges: Boolean): Boolean = inUse && paired && knowsChanges

    /** The wait before the next one: a minute, doubled for each failure in a row, a quarter of an hour at the most. */
    fun nextDelayMs(failures: Int): Long = (EVERY_MS shl failures.coerceIn(0, 10)).coerceAtMost(SLOWEST_MS)

    /** How long to wait before the first check when the phone comes into use, [sinceLastMs] after the last time the companion was asked. */
    fun firstDelayMs(sinceLastMs: Long): Long = if (sinceLastMs < 0 || sinceLastMs >= SOON_AFTER_MS) 1_500L else SOON_AFTER_MS - sinceLastMs
}
