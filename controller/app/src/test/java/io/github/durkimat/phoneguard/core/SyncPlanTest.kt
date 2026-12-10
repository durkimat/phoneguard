package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlanTest {
    private val min = 60_000L

    @Test fun cycleFromTheModeOrWhatItDidBefore() {
        assertEquals(30, SyncPlan.cycle(SyncPlan.Times(every = 30), "gps", 5))
        assertEquals(15, SyncPlan.cycle(SyncPlan.Times(), "off", 5))
        assertEquals(5, SyncPlan.cycle(SyncPlan.Times(), "gps", 5))
        assertEquals(5, SyncPlan.cycle(SyncPlan.Times(), "gps", 1))
        assertEquals(15, SyncPlan.cycle(SyncPlan.Times(), "gps", 0)) // live has its own listener
    }

    @Test fun oldSettingsStillMean() {
        assertEquals(60, SyncPlan.cal(SyncPlan.Times()))
        assertEquals(30, SyncPlan.wa(SyncPlan.Times(), "30"))
        assertEquals(SyncPlan.ON_BUTTON, SyncPlan.wa(SyncPlan.Times(), "open"))
        assertEquals(SyncPlan.OFF, SyncPlan.wa(SyncPlan.Times(wa = 15), "off"))
        assertEquals(120, SyncPlan.wa(SyncPlan.Times(wa = 120), "60"))
    }

    @Test fun jobsShareTheGrid() {
        assertEquals(15 * min, SyncPlan.nextSlot(0, 15))
        assertEquals(30 * min, SyncPlan.nextSlot(15 * min, 15))
        assertEquals(60 * min, SyncPlan.nextSlot(59 * min, 60))
        assertTrue(SyncPlan.due(0, 60, 15, 1))
        assertFalse(SyncPlan.due(100 * min, 60, 15, 145 * min))
        assertTrue(SyncPlan.due(100 * min, 60, 15, 160 * min - 1000)) // a little early still takes its turn
        assertFalse(SyncPlan.due(0, SyncPlan.ON_BUTTON, 15, 1))
        assertFalse(SyncPlan.due(0, SyncPlan.OFF, 15, 1))
    }

    @Test fun aBoostSyncsAsOftenAsEither() {
        val m = SyncPlan.merge(SyncPlan.Times(60, 240, 0, -1, true), SyncPlan.Times(15, 60, -1, 30, false))
        assertEquals(SyncPlan.Times(15, 60, 0, 30, false), m)
    }
}
