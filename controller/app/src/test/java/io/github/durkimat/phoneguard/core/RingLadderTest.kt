package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.RingLadder.RING_AND_VIBRATE
import io.github.durkimat.phoneguard.core.RingLadder.RING_ONLY
import io.github.durkimat.phoneguard.core.RingLadder.SILENT
import io.github.durkimat.phoneguard.core.RingLadder.State
import io.github.durkimat.phoneguard.core.RingLadder.VIBRATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingLadderTest {
    private fun walk(from: State, up: Boolean, presses: Int, kind: Int = RING_AND_VIBRATE, canSilence: Boolean = true): List<State> =
        generateSequence(from) { RingLadder.press(it, up, kind, 10, canSilence) }.drop(1).take(presses).toList()

    @Test fun downGoesThroughTheLevelsThenVibrateThenSilentAndStops() {
        assertEquals(listOf(State(0, 2), State(0, 1), State(VIBRATE, 1), State(SILENT, 1), State(SILENT, 1)), walk(State(RING_AND_VIBRATE, 3), false, 5))
    }

    @Test fun upComesBackThroughVibrateToLevelOne() {
        assertEquals(listOf(State(VIBRATE, 1), State(0, 1), State(0, 2)), walk(State(SILENT, 1), true, 3))
    }

    @Test fun theRingSettingFromBeforeComesBack() {
        assertEquals(State(RING_ONLY, 1), RingLadder.press(State(VIBRATE, 1), true, RING_ONLY, 10, true))
        assertEquals(State(VIBRATE, 1), RingLadder.press(State(RING_ONLY, 1), false, RING_ONLY, 10, true))
    }

    @Test fun vibrateChosenElsewhereAlsoComesBackAtOne() = assertEquals(State(0, 1), RingLadder.press(State(VIBRATE, 7), true, 0, 10, true))

    @Test fun aZeroSetOnTheSoundScreen() {
        assertEquals(State(VIBRATE, 1), RingLadder.press(State(0, 0), false, 0, 10, true))
        assertEquals(State(0, 1), RingLadder.press(State(0, 0), true, 0, 10, true))
    }

    @Test fun theTopHolds() = assertEquals(State(0, 10), RingLadder.press(State(0, 10), true, 0, 10, true))

    @Test fun withoutDoNotDisturbAccessItEndsAtVibrate() = assertEquals(listOf(State(VIBRATE, 1), State(VIBRATE, 1)), walk(State(0, 1), false, 2, canSilence = false))

    @Test fun words() { assertEquals("VIBRATE", RingLadder.word(VIBRATE)); assertEquals("SILENT", RingLadder.word(SILENT)); assertNull(RingLadder.word(RING_ONLY)) }
}
