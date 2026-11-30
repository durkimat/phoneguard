package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.RingLadder.RING
import io.github.durkimat.phoneguard.core.RingLadder.SILENT
import io.github.durkimat.phoneguard.core.RingLadder.State
import io.github.durkimat.phoneguard.core.RingLadder.VIBRATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingLadderTest {
    private fun walk(from: State, up: Boolean, presses: Int, canSilence: Boolean = true): List<State> =
        generateSequence(from) { RingLadder.press(it, up, 10, canSilence) }.drop(1).take(presses).toList()

    @Test fun downGoesThroughTheLevelsThenVibrateThenSilentAndStops() {
        assertEquals(listOf(State(0, 2), State(0, 1), State(VIBRATE, 1), State(SILENT, 1), State(SILENT, 1)), walk(State(RING, 3), false, 5))
    }

    @Test fun upComesBackThroughVibrateToLevelOne() {
        assertEquals(listOf(State(VIBRATE, 1), State(0, 1), State(0, 2)), walk(State(SILENT, 1), true, 3))
    }

    @Test fun vibrateChosenElsewhereAlsoComesBackAtOne() = assertEquals(State(0, 1), RingLadder.press(State(VIBRATE, 7), true, 10, true))

    @Test fun aZeroSetOnTheSoundScreen() {
        assertEquals(State(VIBRATE, 1), RingLadder.press(State(0, 0), false, 10, true))
        assertEquals(State(0, 1), RingLadder.press(State(0, 0), true, 10, true))
    }

    @Test fun theTopHolds() = assertEquals(State(0, 10), RingLadder.press(State(0, 10), true, 10, true))

    @Test fun withoutDoNotDisturbAccessItEndsAtVibrate() = assertEquals(listOf(State(VIBRATE, 1), State(VIBRATE, 1)), walk(State(0, 1), false, 2, canSilence = false))

    @Test fun words() { assertEquals("VIBRATE", RingLadder.word(VIBRATE)); assertEquals("SILENT", RingLadder.word(SILENT)); assertNull(RingLadder.word(RING)) }
}
