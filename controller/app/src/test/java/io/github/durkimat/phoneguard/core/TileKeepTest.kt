package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.TileKeep.Kept
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TileKeepTest {
    private val now = 1_800_000_000_000L
    private val day = 24 * 3600_000L

    @Test fun aPictureIsUsedAgainForAWeek() {
        assertTrue(TileKeep.usable(now, now)); assertTrue(TileKeep.usable(now - 7 * day + 1, now))
        assertFalse(TileKeep.usable(now - 7 * day, now)); assertFalse("dated in the future", TileKeep.usable(now + 2 * day, now))
    }

    @Test fun oldOnesGoAndThenTheOldestBeyondTheLimit() {
        val kept = listOf(Kept("old", now - 8 * day)) + (1..TileKeep.MAX_FILES + 2).map { Kept("t$it", now - it * 1000L) }
        assertEquals(listOf("old", "t${TileKeep.MAX_FILES + 1}", "t${TileKeep.MAX_FILES + 2}"), TileKeep.toDelete(kept, now))
    }
}
