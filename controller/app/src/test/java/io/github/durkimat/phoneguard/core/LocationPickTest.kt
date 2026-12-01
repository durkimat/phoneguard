package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.LocationPick.Fix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPickTest {
    private val t = 1_800_000_000_000L
    private fun fix(p: String, acc: Float, at: Long = t) = Fix(p, at, acc, 51.7, -0.3)

    @Test fun gpsAsksEverythingAndLowAccuracyNeverAsksGps() {
        assertEquals(listOf("gps", "fused", "network"), LocationPick.sources("gps"))
        assertFalse("gps" in LocationPick.sources("network"))
    }

    @Test fun gpsIsPreferredAndOtherwiseTheSmallestCircle() {
        assertEquals("gps", LocationPick.bestFresh(listOf(fix("network", 20f), fix("gps", 45f)))!!.provider)
        assertEquals(40f, LocationPick.bestFresh(listOf(fix("network", 800f), fix("fused", 40f)))!!.acc)
        assertNull(LocationPick.bestFresh(emptyList()))
    }

    @Test fun onlyGpsItselfEndsAGpsSearchHoweverCloseAnotherSourceClaimsToBe() {
        assertFalse(LocationPick.enough("gps", fix("network", 800f)))
        assertFalse(LocationPick.enough("gps", fix("network", 25f))) // a Wi-Fi estimate must not end the search before GPS has answered
        assertFalse(LocationPick.enough("gps", fix("fused", 15f)))   // the combined source can carry that estimate under its own name
        assertTrue(LocationPick.enough("gps", fix("gps", 90f)))
        assertTrue(LocationPick.enough("network", fix("network", 800f)))
    }

    @Test fun withoutGpsTheClosestEstimateIsTheFallBackAndTheNetworkNameWinsATie() {
        assertEquals("network", LocationPick.bestFresh(listOf(fix("fused", 25f), fix("network", 25f)))!!.provider)
        assertEquals("network", LocationPick.bestFresh(listOf(fix("network", 25.4f), fix("fused", 24.6f)))!!.provider) // the same to the metre
        assertEquals("fused", LocationPick.bestFresh(listOf(fix("network", 60f), fix("fused", 30f)))!!.provider)
        assertEquals("gps", LocationPick.bestFresh(listOf(fix("network", 5f), fix("gps", 80f)))!!.provider) // GPS first, even when it claims less
    }

    @Test fun whileFollowingGpsIsNotBlurredByAnotherSourceThatClaimsToBeClose() {
        val now = t + 100_000
        assertTrue(LocationPick.keepWhileFollowing(fix("gps", 40f), now - 5_000, now))
        assertFalse(LocationPick.keepWhileFollowing(fix("network", 25f), now - 5_000, now))
        assertFalse(LocationPick.keepWhileFollowing(fix("fused", 10f), now - 29_000, now))
        assertTrue(LocationPick.keepWhileFollowing(fix("network", 25f), now - 31_000, now)) // GPS has gone quiet: the estimate is the best there is
        assertTrue(LocationPick.keepWhileFollowing(fix("network", 25f), 0, now))
    }

    @Test fun onlyAPositionTakenDuringTheSearchIsNew() {
        assertTrue(LocationPick.isFresh(fix("gps", 5f, t - 20_000), t)); assertFalse(LocationPick.isFresh(fix("gps", 5f, t - 3_600_000), t))
    }

    @Test fun theNewestKeptPositionIsTheFallBack() {
        assertEquals(t - 1000, LocationPick.newestOld(listOf(fix("gps", 5f, t - 9000), fix("network", 900f, t - 1000)))!!.takenAt)
        assertEquals(5f, LocationPick.newestOld(listOf(fix("network", 900f), fix("gps", 5f)))!!.acc)
    }

    @Test fun theReasonSaysWhatStoodInTheWay() {
        assertEquals("permission", LocationPick.reason(false, true, mapOf("gps" to "on")))
        assertEquals("off", LocationPick.reason(true, false, mapOf("gps" to "off")))
        assertEquals("no_source", LocationPick.reason(true, true, mapOf("network" to "absent", "fused" to "absent")))
        assertEquals("timeout", LocationPick.reason(true, true, mapOf("gps" to "on", "network" to "absent")))
    }

    /** The owner saw "34 satellites, could use 0": a listed satellite need not have any signal. */
    @Test fun listedSatellitesAreToldApartFromOnesWithASignal() {
        val sky = LocationPick.Sky().with(listOf(0f, 0f, 21.4f, 18f, 0f), 0).with(listOf(0f, 24.6f, 0f), 0)
        assertEquals(LocationPick.Sky(listed = 5, heard = 2, strongest = 25, used = 0), sky)
    }
}
