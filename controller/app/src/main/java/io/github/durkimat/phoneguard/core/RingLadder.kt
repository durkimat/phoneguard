package io.github.durkimat.phoneguard.core

/**
 * What one press of a volume key does to the ringer when nothing is ringing: down the ringer levels to one, then Vibrate, then Silent; up the same way
 * back, to level one with the ring setting from before. The ringer is the phone's own four choices ([RING_AND_VIBRATE]..[SILENT]); the level is in the
 * volume bar's blocks. The Messages level is not part of it. Pure, tested without a phone.
 */
object RingLadder {
    const val RING_AND_VIBRATE = 0; const val RING_ONLY = 1; const val VIBRATE = 2; const val SILENT = 3

    data class State(val ringer: Int, val level: Int)

    /**
     * [kind] is the ringing choice to come back to ([RING_AND_VIBRATE] or [RING_ONLY]), [max] the loudest level, and [canSilence] whether the phone may
     * be made silent (it needs Do Not Disturb access): without it the ladder ends at Vibrate. Under a ringing choice the level is never taken to
     * zero: the step below one is Vibrate (a zero set on the Sound screen steps the same way).
     */
    fun press(now: State, up: Boolean, kind: Int, max: Int, canSilence: Boolean): State = when (now.ringer) {
        VIBRATE -> if (up) State(kind.coerceIn(RING_AND_VIBRATE, RING_ONLY), 1) else if (canSilence) State(SILENT, now.level) else now
        SILENT -> if (up) State(VIBRATE, now.level) else now
        else -> when {
            up -> State(now.ringer, (now.level + 1).coerceAtMost(max))
            now.level > 1 -> State(now.ringer, now.level - 1)
            else -> State(VIBRATE, 1)
        }
    }

    /** The words the volume bar shows instead of "RING" when the ringer makes no sound; null while it rings. */
    fun word(ringer: Int): String? = when (ringer) { VIBRATE -> "VIBRATE"; SILENT -> "SILENT"; else -> null }
}
