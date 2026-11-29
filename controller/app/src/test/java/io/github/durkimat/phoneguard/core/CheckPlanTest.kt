package io.github.durkimat.phoneguard.core

import org.junit.Assert.*
import org.junit.Test

class CheckPlanTest {
    @Test fun onlyAPhoneInUseWithACompanionThatCanAnswerAsks() {
        assertTrue(CheckPlan.wanted(true, true, true))
        assertFalse(CheckPlan.wanted(false, true, true)); assertFalse(CheckPlan.wanted(true, false, true)); assertFalse(CheckPlan.wanted(true, true, false))
    }

    @Test fun everyMinuteBackingOffToAQuarterOfAnHourWhileItFails() {
        assertEquals(listOf(60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 900_000L), (0..5).map { CheckPlan.nextDelayMs(it) })
        assertEquals(900_000L, CheckPlan.nextDelayMs(1000))
    }

    @Test fun unlockingAsksAtOnceUnlessItWasJustAsked() {
        assertEquals(1_500L, CheckPlan.firstDelayMs(-1)); assertEquals(1_500L, CheckPlan.firstDelayMs(CheckPlan.SOON_AFTER_MS))
        assertEquals(15_000L, CheckPlan.firstDelayMs(5_000))
    }
}
