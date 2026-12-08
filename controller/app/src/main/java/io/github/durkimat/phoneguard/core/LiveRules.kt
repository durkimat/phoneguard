package io.github.durkimat.phoneguard.core

/**
 * The rules for the two live commands the companion can send, "ring" (find my phone) and "message" (a note on the screen), and for the
 * status fields the phone reports at each sync. Pure: no Android types. The ringer and plug values are Android's own constants, written
 * as numbers here so the mapping can be tested.
 */
object LiveRules {
    const val RING = "ring"
    const val MESSAGE = "message"

    /** A ring asked for more than this long after it was sent is not made (the owner has moved on). */
    const val RING_MAX_AGE_MS = 60 * 60_000L
    /** A message older than this is not shown. */
    const val MESSAGE_MAX_AGE_MS = 24 * 60 * 60_000L
    const val RING_MAX_S = 120
    const val RING_DEFAULT_S = 30
    const val TEXT_MAX = 1000
    const val FROM_MAX = 60

    fun isLive(kind: String) = kind == RING || kind == MESSAGE

    /** Why a ring is not made now, or null when it can ring. */
    fun ringRefusal(ageMs: Long, inCall: Boolean, ringing: Boolean): String? = when {
        ageMs > RING_MAX_AGE_MS -> "too old"
        inCall -> "in a call"
        ringing -> "already ringing"
        else -> null
    }

    /** Why a message is not shown, or null when it can be. */
    fun messageRefusal(ageMs: Long, text: String): String? = when {
        ageMs > MESSAGE_MAX_AGE_MS -> "too old"
        clipText(text).isEmpty() -> "no text"
        else -> null
    }

    /** The ring length in seconds: a missing or zero length is the default, and the longest is [RING_MAX_S]. */
    fun ringSeconds(raw: Int): Int = if (raw <= 0) RING_DEFAULT_S else raw.coerceAtMost(RING_MAX_S)

    /** The pop-up's sender line, "From Home" when the command gives no name. */
    fun fromLine(from: String): String = "From " + from.trim().take(FROM_MAX).ifEmpty { "Home" }

    fun clipText(text: String): String = text.trim().take(TEXT_MAX)

    // ---- the status fields at each sync

    /** Battery "plugged" bits: AC 1, USB 2, wireless 4. Charging means something is plugged in. */
    fun charging(plugged: Int): Boolean = plugged != 0

    fun plugName(plugged: Int): String = when {
        (plugged and 1) != 0 -> "ac"
        (plugged and 4) != 0 -> "wireless"
        (plugged and 2) != 0 -> "usb"
        else -> ""
    }

    fun netName(wifi: Boolean, cellular: Boolean): String = when {
        wifi -> "wifi"
        cellular -> "mobile"
        else -> "none"
    }

    /** AudioManager's ringer modes: silent 0, vibrate 1, normal 2. */
    fun ringerName(mode: Int): String = when (mode) {
        0 -> "silent"
        1 -> "vibrate"
        else -> "normal"
    }

    /** The earliest time (epoch ms) after [now] among [candidates], or 0 when there is none. */
    fun nextAlarm(now: Long, candidates: List<Long>): Long = candidates.filter { it > now }.minOrNull() ?: 0L
}
