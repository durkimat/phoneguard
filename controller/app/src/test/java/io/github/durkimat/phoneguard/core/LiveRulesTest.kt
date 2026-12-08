package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRulesTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val day = 24 * hour

    @Test fun onlyRingAndMessageAreLive() {
        assertTrue(LiveRules.isLive("ring"))
        assertTrue(LiveRules.isLive("message"))
        assertFalse(LiveRules.isLive("sysupdate"))
        assertFalse(LiveRules.isLive("install"))
    }

    @Test fun aRingOlderThanAnHourIsTooOld() {
        assertNull(LiveRules.ringRefusal(hour, inCall = false, ringing = false))
        assertEquals("too old", LiveRules.ringRefusal(hour + 1, inCall = false, ringing = false))
    }

    @Test fun aRingIsRefusedDuringACallOrOverAnotherRing() {
        assertEquals("in a call", LiveRules.ringRefusal(0, inCall = true, ringing = false))
        assertEquals("already ringing", LiveRules.ringRefusal(0, inCall = false, ringing = true))
        // too old wins over the other reasons: nothing is done for an old command
        assertEquals("too old", LiveRules.ringRefusal(2 * hour, inCall = true, ringing = true))
    }

    @Test fun aMessageOlderThanADayIsTooOldAndAnEmptyOneIsRefused() {
        assertNull(LiveRules.messageRefusal(day, "hello"))
        assertEquals("too old", LiveRules.messageRefusal(day + 1, "hello"))
        assertEquals("no text", LiveRules.messageRefusal(0, "   "))
    }

    @Test fun ringLengthIsClampedToTwoMinutes() {
        assertEquals(30, LiveRules.ringSeconds(0))
        assertEquals(30, LiveRules.ringSeconds(-5))
        assertEquals(45, LiveRules.ringSeconds(45))
        assertEquals(120, LiveRules.ringSeconds(600))
    }

    @Test fun theSenderLineFallsBackToHome() {
        assertEquals("From Home", LiveRules.fromLine(""))
        assertEquals("From Home", LiveRules.fromLine("   "))
        assertEquals("From Mum", LiveRules.fromLine(" Mum "))
        assertEquals("From " + "a".repeat(60), LiveRules.fromLine("a".repeat(100)))
    }

    @Test fun messageTextIsTrimmedAndClipped() {
        assertEquals("hi", LiveRules.clipText("  hi  "))
        assertEquals(1000, LiveRules.clipText("x".repeat(5000)).length)
    }

    @Test fun plugMappingFollowsTheBatteryBits() {
        assertEquals("", LiveRules.plugName(0))
        assertEquals("ac", LiveRules.plugName(1))
        assertEquals("usb", LiveRules.plugName(2))
        assertEquals("wireless", LiveRules.plugName(4))
        assertEquals("ac", LiveRules.plugName(1 or 2))
        assertFalse(LiveRules.charging(0))
        assertTrue(LiveRules.charging(2))
    }

    @Test fun networkPrefersWifiThenMobileThenNone() {
        assertEquals("wifi", LiveRules.netName(wifi = true, cellular = true))
        assertEquals("mobile", LiveRules.netName(wifi = false, cellular = true))
        assertEquals("none", LiveRules.netName(wifi = false, cellular = false))
    }

    @Test fun ringerModesUseAudioManagerValues() {
        assertEquals("silent", LiveRules.ringerName(0))
        assertEquals("vibrate", LiveRules.ringerName(1))
        assertEquals("normal", LiveRules.ringerName(2))
    }

    @Test fun nextAlarmIsTheEarliestFutureOneOrZero() {
        assertEquals(200L, LiveRules.nextAlarm(100L, listOf(50L, 300L, 200L)))
        assertEquals(0L, LiveRules.nextAlarm(100L, listOf(50L, 100L)))
        assertEquals(0L, LiveRules.nextAlarm(100L, emptyList()))
    }
}
