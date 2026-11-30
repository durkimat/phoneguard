package io.github.durkimat.phoneguard.core

/**
 * How long the radios are kept up for a job that needs the network while the phone rests. Each job says how long it may take; the window lasts until
 * the longest of those running ends, and closes a moment after the last one finishes. (It used to be 90 s whatever the job was, so a long position
 * search followed by a slow check-in could lose Wi-Fi and data before anything was sent.) Pure, tested without a phone.
 */
class CheckWindow {
    var start = 0L
        private set
    var until = 0L
        private set
    private var jobs = 0

    fun open(now: Long) = now < until

    /** A job starts and may take [forMs]. A window still open carries on, so the wait before mobile data is used does not start again. */
    fun begin(now: Long, forMs: Long) {
        if (!open(now)) start = now
        jobs++
        until = maxOf(until, now + forMs)
    }

    /** A job is done; true when it was the last, and the window now closes [TAIL_MS] later. */
    fun end(now: Long): Boolean {
        if (--jobs > 0) return false
        jobs = 0
        until = minOf(until, now + TAIL_MS)
        return true
    }

    companion object {
        const val DEFAULT_MS = 90_000L
        const val TAIL_MS = 5_000L

        /**
         * A check-in: up to 20 s waiting for a network, 40 s more after switching mobile data on, 15 s to connect and 20 s for the answer (95 s),
         * with room for what follows the answer.
         */
        const val CHECK_IN_MS = 150_000L

        /** Room beyond the position search itself, so the radios are still up when the sending job opens its own time. */
        const val AFTER_SEARCH_MS = 45_000L
    }
}
