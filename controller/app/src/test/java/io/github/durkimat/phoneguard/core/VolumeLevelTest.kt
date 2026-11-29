package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeLevelTest {
    @org.junit.Test fun everyPressMovesTheBarByExactlyOneBlock() {
        for (max in listOf(5, 7, 10, 15, 25, 150)) {
            var cur = 0
            for (block in 1..minOf(max, 10)) { cur = VolumeLevel.step(cur, max, true); org.junit.Assert.assertEquals("up $max", block, VolumeLevel.position(cur, max)) }
            org.junit.Assert.assertEquals(max, cur); org.junit.Assert.assertEquals(max, VolumeLevel.step(cur, max, true))
            for (block in minOf(max, 10) - 1 downTo 0) { cur = VolumeLevel.step(cur, max, false); org.junit.Assert.assertEquals("down $max", block, VolumeLevel.position(cur, max)) }
            org.junit.Assert.assertEquals(0, cur)
        }
        // from a level between two blocks (set by something else), a press still moves the bar one block
        for (start in 1..14) org.junit.Assert.assertEquals(VolumeLevel.position(start, 15) + 1, VolumeLevel.position(VolumeLevel.step(start, 15, true), 15))
    }

    @Test fun theLowestSoundIsOneBlockAndTheHighestIsAll() {
        for (max in listOf(5, 7, 15, 100)) { assertEquals(1, VolumeLevel.blocks(1, max)); assertEquals(10, VolumeLevel.blocks(max, max)) }
    }

    @Test fun zeroOnlyWhenOffAndNeverBackwards() {
        assertEquals(0, VolumeLevel.blocks(0, 7)); assertEquals(0, VolumeLevel.blocks(3, 7, muted = true))
        for (max in listOf(5, 7, 15)) {
            val steps = (1..max).map { VolumeLevel.blocks(it, max) }
            assertTrue("$max: $steps", steps.zipWithNext().all { it.first <= it.second })
        }
    }

    @Test fun sevenLevelsAreSevenDifferentSteps() {
        assertEquals(listOf(1, 3, 4, 6, 7, 9, 10), (1..7).map { VolumeLevel.blocks(it, 7) })
    }
}
