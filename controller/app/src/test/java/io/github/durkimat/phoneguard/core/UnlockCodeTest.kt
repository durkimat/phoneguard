package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnlockCodeTest {
    private val key = "00".repeat(32)

    // the same values the companion's test prints (companion/worker/test/unlock.test.mjs)
    @Test fun valuesMatchTheCompanion() {
        assertEquals("491626", UnlockCode.digits(key, 1000, "day", 60)); assertEquals("566745", UnlockCode.digits(key, 1000, "day", 30))
        assertEquals("305308", UnlockCode.digits(key, 1000, "full", 60)); assertEquals("196297", UnlockCode.digits(key, 1001, "day", 60))
    }

    @Test fun matchWindowModeAndLength() {
        val at = 1000 * UnlockCode.WINDOW_MS + 5000
        val h = UnlockCode.match(key, listOf("day"), at, "491626")!!
        assertEquals("day", h.mode); assertEquals(60, h.minutes); assertEquals(1000L, h.window)
        assertEquals(30, UnlockCode.match(key, listOf("day"), at + UnlockCode.WINDOW_MS, "566745")!!.minutes)   // typed one window later
        assertNull(UnlockCode.match(key, listOf("day"), at + 2 * UnlockCode.WINDOW_MS, "491626"))   // too late
        assertNull(UnlockCode.match(key, listOf("full"), at, "491626"))   // a mode the parent did not allow
        assertNull(UnlockCode.match("11".repeat(32), listOf("day"), at, "491626"))
        assertNull(UnlockCode.match(key, listOf("day"), at, "49162"))
    }

    @Test fun dialledShape() {
        assertEquals("491626", UnlockCode.digitsIn("*#491626")); assertEquals("491626", UnlockCode.digitsIn("*#491626#"))
        for (t in listOf("491626", "*491626", "*#49162", "*#4916266", "+*#491626", "*#491626##", "112")) assertNull(t, UnlockCode.digitsIn(t))
    }

    @Test fun lockoutGrows() {
        assertEquals(listOf(0, 0, 0, 0, 15, 0, 0, 0, 0, 30, 0), (1..11).map { UnlockCode.lockMinutes(it) })
        assertEquals(1440, UnlockCode.lockMinutes(500))
    }
}
