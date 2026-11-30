package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckWindowTest {
    private fun s(n: Long) = n * 1000

    /** The owner's concern (2026-11-30): a full 90 s search and then a slow send must never find the radios switched off. */
    @Test fun theRadiosStayUpThroughAFullSearchAndTheSlowestSend() {
        val w = CheckWindow()
        val search = LocationPick.searchMs("gps")
        w.begin(0, search + CheckWindow.AFTER_SEARCH_MS)
        for (t in 0..search step 1000) assertTrue("searching at ${t / 1000} s", w.open(t))
        // the search runs to its end (and a little over: a slow phone), then the send opens its own time before the search lets go
        val sendAt = search + s(10)
        assertTrue(w.open(sendAt))
        w.begin(sendAt, CheckWindow.CHECK_IN_MS)
        assertFalse("the send is still running", w.end(sendAt))
        for (t in sendAt..sendAt + s(95) step 1000) assertTrue("sending at ${t / 1000} s", w.open(t))
        assertEquals("the same window: mobile data does not wait its 20 s again", 0L, w.start)
    }

    @Test fun itClosesAMomentAfterTheLastJob() {
        val w = CheckWindow()
        w.begin(0, CheckWindow.CHECK_IN_MS); w.begin(s(1), CheckWindow.DEFAULT_MS)
        assertFalse(w.end(s(3))); assertTrue(w.open(s(100)))
        assertTrue(w.end(s(20))); assertTrue(w.open(s(24))); assertFalse(w.open(s(26)))
    }

    @Test fun aJobThatNeverEndsCannotKeepTheRadiosOnForGood() {
        val w = CheckWindow(); w.begin(0, CheckWindow.CHECK_IN_MS)
        assertFalse(w.open(CheckWindow.CHECK_IN_MS))
    }

    @Test fun aShorterJobDoesNotCutALongerOneShort() {
        val w = CheckWindow(); w.begin(0, s(150)); w.begin(s(1), s(30))
        assertTrue(w.open(s(140)))
    }

    @Test fun aNewWindowStartsItsOwnClock() {
        val w = CheckWindow(); w.begin(0, s(90)); w.end(s(2)); w.begin(s(600), s(90))
        assertEquals(s(600), w.start)
    }
}
