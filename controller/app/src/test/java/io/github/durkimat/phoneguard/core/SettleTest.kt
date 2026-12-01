package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.LocationPick.Fix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettleTest {
    private val t = 1_800_000_000_000L
    private val metre = 1.0 / 111_195.0 // of latitude
    /** A position [sec] seconds in, [north] metres north of the true spot. */
    private fun at(sec: Int, north: Double, acc: Float, provider: String = "gps") = Fix(provider, t + sec * 1000L, acc, 51.7 + north * metre, -0.3)
    private fun steady(from: Int, to: Int, north: Double = 0.0, acc: Float = 6f) = (from..to).map { at(it, north + (it % 3) - 1, acc) }

    @Test fun neverBeforeTheMinimumHoweverSteady() {
        assertFalse(Settle.settled(steady(0, 19), 19_000))
        assertTrue(Settle.settled(steady(0, 20), 20_000))
    }

    @Test fun positionsStillMovingDoNotAgree() {
        val walking = (0..25).map { at(it, it * 4.0, 8f) }
        assertFalse(Settle.settled(walking, 25_000))
    }

    @Test fun aClaimStillImprovingIsWaitedFor() {
        val improving = steady(0, 17, acc = 30f) + steady(18, 25, acc = 8f)
        assertFalse(Settle.settled(improving, 25_000))
        assertTrue(Settle.settled(improving + steady(26, 34, acc = 8f), 34_000))
    }

    @Test fun anEarlyPositionClaimingTooMuchIsNeverSent() {
        // the case seen on the phone: 80 m out while claiming 10 m, then right
        val seen = listOf(at(0, 80.0, 4f)) + steady(1, 24, acc = 9f)
        val sent = Settle.choose(seen)!!
        assertTrue(Settle.apart(sent, at(0, 0.0, 1f)) < 3f)
        assertTrue(sent.takenAt > t + 16_000)
    }

    @Test fun oneRepeatedPositionFromTwoSourcesIsNotAgreement() {
        val few = listOf(at(0, 0.0, 8f), at(24, 0.0, 8f), at(24, 0.0, 8f, "fused"), at(25, 0.0, 8f), at(25, 0.0, 8f, "fused"))
        assertFalse(Settle.settled(few, 25_000))
    }

    @Test fun whenTimeRunsOutTheLatestIsSentAndOneAloneStillGoes() {
        val moving = (70..85).map { at(it, it.toDouble(), if (it == 71) 3f else 20f) } // the best claim of all is an old one
        assertTrue(Settle.choose(moving)!!.takenAt >= t + 78_000)
        assertEquals(at(3, 12.0, 40f), Settle.choose(listOf(at(3, 12.0, 40f))))
        assertNull(Settle.choose(emptyList()))
    }

    @Test fun distanceIsInMetres() {
        assertEquals(50f, Settle.apart(at(0, 0.0, 1f), at(0, 50.0, 1f)), 0.5f)
    }
}
