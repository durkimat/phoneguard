package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeCodeTest {
    private val key = "00".repeat(32)

    // the same values the companion's test prints (companion/worker/test/wake.test.mjs)
    @Test fun valuesMatchTheCompanion() {
        assertEquals("40236413", WakeCode.digits(key, 1)); assertEquals("72739188", WakeCode.digits(key, 2))
        assertEquals("51792331", WakeCode.digits(key, 3)); assertEquals("81752470", WakeCode.digits(key, 20))
    }

    @Test fun matchesInsideTheWindowOnly() {
        assertEquals(1L, WakeCode.match(key, 0, "pg-wake 40236413"))
        assertEquals(20L, WakeCode.match(key, 0, "pg-wake 81752470"))
        assertEquals(0L, WakeCode.match(key, 1, "pg-wake 40236413"))   // used already
        assertEquals(0L, WakeCode.match(key, 20, "pg-wake 40236413"))
        assertEquals(0L, WakeCode.match("11".repeat(32), 0, "pg-wake 40236413"))   // another phone's key
    }

    @Test fun onlyTheWholeMessageCounts() {
        for (t in listOf("hi pg-wake 40236413", "pg-wake 40236413 ", "pg-wake 40236413\n", " pg-wake 40236413", "PG-WAKE 40236413", "pg-wake 4023641", "pg-wake 402364131", "pg-wake  40236413")) {
            assertNull(t, WakeCode.digitsIn(t)); assertEquals(t, 0L, WakeCode.match(key, 0, t))
        }
        assertEquals("40236413", WakeCode.digitsIn("pg-wake 40236413"))
    }

    @Test fun badKeysNeverMatch() { assertEquals(0L, WakeCode.match("", 0, "pg-wake 40236413")); assertEquals(0L, WakeCode.match("zz".repeat(32), 0, "pg-wake 40236413")) }
}
