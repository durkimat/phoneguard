package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.FollowPlan.Command
import io.github.durkimat.phoneguard.core.FollowPlan.Run
import io.github.durkimat.phoneguard.core.FollowPlan.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FollowPlanTest {
    private val t = 1_800_000_000_000L
    private fun min(n: Long) = n * 60_000L
    private val running = FollowPlan.apply(State(), Command("a", 15), t).state

    @Test fun theClockStartsWhenThePhoneHearsOfIt() {
        assertEquals(Run("a", t, 15), running.run); assertEquals(min(15), FollowPlan.leftMs(running.run!!, t)); assertEquals(min(5), FollowPlan.leftMs(running.run!!, t + min(10)))
    }

    @Test fun hearingItAgainDoesNotRestartTheClock() = assertEquals(t, FollowPlan.apply(running, Command("a", 15), t + min(7)).state.run!!.startedAt)

    @Test fun extendingKeepsTheStartAndNeverPassesThreeHours() {
        assertEquals(Run("a", t, 30), FollowPlan.apply(running, Command("a", 30), t + min(5)).state.run)
        assertEquals(180, FollowPlan.apply(running, Command("a", 999), t).state.run!!.mins)
    }

    @Test fun itEndsOnItsOwnAtTheTime() {
        assertNull(FollowPlan.expire(running, t + min(15) - 1).ended)
        val done = FollowPlan.expire(running, t + min(15))
        assertEquals("a", done.ended!!.id); assertNull(done.state.run)
        assertNull("the same request heard again stays over", FollowPlan.apply(done.state, Command("a", 15), t + min(16)).state.run)
    }

    @Test fun stopEndsItAndACancelledRequestNeverStarts() {
        val stopped = FollowPlan.apply(running, Command("a", 15, stop = true), t + min(2))
        assertEquals("a", stopped.ended!!.id); assertNull(stopped.state.run)
        val cancelled = FollowPlan.apply(State(), Command("b", 5, stop = true), t)
        assertNull(cancelled.ended); assertNull(FollowPlan.apply(cancelled.state, Command("b", 5), t + 1).state.run)
    }

    @Test fun aStopForAnotherRequestLeavesThisOneRunning() = assertEquals("a", FollowPlan.apply(running, Command("old", 5, stop = true), t).state.run!!.id)

    @Test fun aNewRequestReplacesTheOldWhichStaysOver() {
        val next = FollowPlan.apply(running, Command("c", 5), t + min(1))
        assertEquals("c", next.state.run!!.id); assertEquals("a", next.ended!!.id)
        assertEquals("c", FollowPlan.apply(next.state, Command("a", 15), t + min(2)).state.run!!.id)
    }

    @Test fun aClockSetBackCannotStretchIt() { assertEquals(min(15), FollowPlan.leftMs(running.run!!, t - min(600))); assertEquals(0L, FollowPlan.ranMs(running.run!!, t - min(600))) }

    @Test fun onlyTheLastDozenAreRemembered() {
        var s = State(); for (i in 1..20) s = FollowPlan.apply(s, Command("x$i", 5, stop = true), t).state
        assertEquals(12, s.over.size); assertEquals("x20", s.over.last())
    }
}
