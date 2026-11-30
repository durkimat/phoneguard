package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.RingLadder.RING
import io.github.durkimat.phoneguard.core.RingLadder.SILENT
import io.github.durkimat.phoneguard.core.RingLadder.VIBRATE

/**
 * The volume mixer (agreed 2026-11-30): what its rows show and what can be changed. Opened with D-pad down from the volume bar the side keys raise.
 * Up and down choose a row, left, right and the side keys change it, OK ticks Vibrate. Pure, tested without a phone.
 */
object Mixer {
    const val RINGER = 0; const val MESSAGES = 1; const val MEDIA = 2; const val CALLS = 3

    /** A level in the volume bar's blocks: [cur] of [max]. */
    data class Level(val cur: Int, val max: Int)

    /** What the phone is doing now. [fixed] is the words of a mode that fixes the sound, or null; [mediaName] another device the music is on, or null. */
    data class Now(val ringer: Int, val fixed: String?, val ring: Level, val messages: Level, val media: Level, val calls: Level,
                   val vibrateCalls: Boolean, val vibrateMessages: Boolean, val mediaName: String? = null)

    /**
     * One row. [word] stands for the level (Vibrate, Silent); [vibrate] is the tick, or null for a row without one. [levelLive] and [tickLive] are
     * false for what is greyed out: it keeps its value and the keys leave it alone (a Messages level while the ringer is quiet).
     */
    data class Row(val id: Int, val name: String, val level: Level, val word: String?, val vibrate: Boolean?, val levelLive: Boolean, val tickLive: Boolean)

    fun rows(n: Now): List<Row> {
        val quiet = n.ringer == VIBRATE || n.ringer == SILENT
        val free = n.fixed == null
        return listOf(
            // the Ringer's own level stays live in Vibrate and Silent: right brings the sound back
            Row(RINGER, "Ringer", if (quiet) Level(0, n.ring.max) else n.ring, RingLadder.word(n.ringer), n.vibrateCalls, free, free),
            Row(MESSAGES, "Messages", n.messages, null, n.vibrateMessages, free && !quiet, free),
            Row(MEDIA, n.mediaName ?: "Media", n.media, null, null, true, false),
            Row(CALLS, "Calls", n.calls, null, null, true, false),
        )
    }

    /** The line under the rows: why something is greyed out, or null. */
    fun note(n: Now): String? = when {
        n.fixed != null -> n.fixed
        n.ringer == VIBRATE -> "Messages follow Vibrate"
        n.ringer == SILENT -> "Silent: nothing buzzes"
        else -> null
    }

    /** The row up or down from [selected], going round at the ends. */
    fun move(selected: Int, down: Boolean, count: Int = 4): Int = (selected + (if (down) 1 else count - 1)) % count

    /** Whether a tick is drawn greyed: in Silent nothing buzzes whatever it says (it can still be changed for later). */
    fun tickFaded(n: Now, row: Row): Boolean = !row.tickLive || n.ringer == SILENT
}
