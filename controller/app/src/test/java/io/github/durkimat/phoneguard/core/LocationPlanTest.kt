package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPlanTest {
    private val now = 1_800_000_000_000L
    private fun min(n: Long) = n * 60_000L
    private fun set(saved: LocationPlan.Saved, mode: String = "gps", every: Int = 15, boot: Int = 7, listening: Boolean = false) = LocationPlan.mustSetUp(saved, mode, every, boot, now, listening)
    private val running = LocationPlan.Saved("gps/15", 7, now + min(10))

    @Test fun anUnchangedScheduleThatIsRunningIsLeftAlone() {
        assertFalse(set(running))
        assertFalse(set(running.copy(dueAt = now - min(20)))) // a sleeping phone may be late
    }

    @Test fun aRestartSetsItUpAgainThoughNothingElseChanged() {
        assertTrue(set(running, boot = 8))
        assertTrue(set(LocationPlan.Saved("gps/15", 0, 0))) // saved by an older version, which kept no more than the schedule
    }

    @Test fun aReportLongOverdueMeansTheTimerHasStopped() {
        assertTrue(set(running.copy(dueAt = now - min(31))))
        assertFalse(set(LocationPlan.Saved("gps/240", 7, now - min(400)), every = 240))
        assertTrue(set(LocationPlan.Saved("gps/240", 7, now - min(481)), every = 240))
        assertTrue(set(running.copy(dueAt = now + min(60 * 24)))) // the clock went back a day
    }

    @Test fun aChangeOfModeOrIntervalSetsItUpAndOffStaysOff() {
        assertTrue(set(running, every = 5)); assertTrue(set(running, mode = "network")); assertTrue(set(running, mode = "off"))
        assertFalse(set(LocationPlan.Saved("off/15", 7, 0), mode = "off", boot = 9))
    }

    @Test fun liveReportsNeedAListenerInThisProcess() {
        val live = LocationPlan.Saved("gps/0", 7, 0)
        assertTrue(set(live, every = 0, listening = false)); assertFalse(set(live, every = 0, listening = true))
    }

    @Test fun anAppUpdateStartsReportingAgainAtOnce() {
        val saved = running.copy(app = "0.6.8")
        assertTrue(LocationPlan.mustSetUp(saved, "gps", 15, 7, now, false, "0.6.9"))
        assertFalse(LocationPlan.mustSetUp(saved, "gps", 15, 7, now, false, "0.6.8"))
        assertFalse(LocationPlan.mustSetUp(LocationPlan.Saved("off/15", 7, 0, "0.6.8"), "off", 15, 7, now, false, "0.6.9"))
    }
}
