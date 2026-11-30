package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.Mixer.Level
import io.github.durkimat.phoneguard.core.RingLadder.RING
import io.github.durkimat.phoneguard.core.RingLadder.SILENT
import io.github.durkimat.phoneguard.core.RingLadder.VIBRATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixerTest {
    private fun now(ringer: Int = RING, fixed: String? = null, mediaName: String? = null) =
        Mixer.Now(ringer, fixed, Level(7, 10), Level(4, 10), Level(6, 10), Level(4, 5), true, false, mediaName)

    @Test fun fourRowsWithTicksOnTheFirstTwo() {
        val r = Mixer.rows(now())
        assertEquals(listOf("Ringer", "Messages", "Media", "Calls"), r.map { it.name })
        assertEquals(listOf(true, false, null, null), r.map { it.vibrate })
        assertTrue(r.all { it.levelLive }); assertNull(Mixer.note(now()))
    }

    @Test fun inVibrateTheMessagesLevelIsKeptAndGreyedButItsTickStillWorks() {
        val (ringer, messages) = Mixer.rows(now(VIBRATE))
        assertEquals("VIBRATE", ringer.word); assertEquals(Level(0, 10), ringer.level); assertTrue(ringer.levelLive)
        assertEquals(Level(4, 10), messages.level); assertFalse(messages.levelLive); assertTrue(messages.tickLive)
        assertFalse(Mixer.tickFaded(now(VIBRATE), messages))
        assertEquals("Messages follow Vibrate", Mixer.note(now(VIBRATE)))
    }

    @Test fun inSilentTheTicksAreGreyedBecauseNothingBuzzes() {
        val n = now(SILENT)
        assertTrue(Mixer.rows(n).take(2).all { Mixer.tickFaded(n, it) })
        assertEquals("SILENT", Mixer.rows(n)[0].word)
    }

    @Test fun aModeThatFixesTheSoundGreysRingerAndMessagesAndSaysWhy() {
        val n = now(VIBRATE, fixed = "School mode: vibrate")
        val r = Mixer.rows(n)
        assertTrue(r.take(2).none { it.levelLive || it.tickLive }); assertTrue(r.drop(2).all { it.levelLive })
        assertEquals("School mode: vibrate", Mixer.note(n))
    }

    @Test fun musicOnAnotherDeviceIsNamed() = assertEquals("KITCHEN", Mixer.rows(now(mediaName = "KITCHEN"))[Mixer.MEDIA].name)

    @Test fun upAndDownGoRound() { assertEquals(3, Mixer.move(0, false)); assertEquals(0, Mixer.move(3, true)); assertEquals(2, Mixer.move(1, true)) }
}
