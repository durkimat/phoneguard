package io.github.durkimat.phoneguard.core

/**
 * What one press of a volume key does to the ringer when nothing is ringing: down the ringer levels to one, then Vibrate, then Silent; up the same way
 * back, to level one. The ringer is Ring, Vibrate or Silent (what vibrates is the two Vibrate ticks, see [Mixer]); the level is in the volume bar's
 * blocks. The Messages level is not part of it. Pure, tested without a phone.
 */
object RingLadder {
    /** The values kept on the phone: 1 was "ring only", which became Ring with both Vibrate ticks off. */
    const val RING = 0; const val VIBRATE = 2; const val SILENT = 3

    data class State(val ringer: Int, val level: Int)

    /**
     * [max] is the loudest level and [canSilence] whether the phone may be made silent (it needs Do Not Disturb access): without it the ladder ends
     * at Vibrate. With Ring the level is never taken to zero: the step below one is Vibrate (a zero set on the Sound screen steps the same way).
     */
    fun press(now: State, up: Boolean, max: Int, canSilence: Boolean): State = when (now.ringer) {
        VIBRATE -> if (up) State(RING, 1) else if (canSilence) State(SILENT, now.level) else now
        SILENT -> if (up) State(VIBRATE, now.level) else now
        else -> when {
            up -> State(RING, (now.level + 1).coerceAtMost(max))
            now.level > 1 -> State(RING, now.level - 1)
            else -> State(VIBRATE, 1)
        }
    }

    /** The words the volume bar shows instead of "RING" when the ringer makes no sound; null while it rings. */
    fun word(ringer: Int): String? = when (ringer) { VIBRATE -> "VIBRATE"; SILENT -> "SILENT"; else -> null }
}
