package io.github.durkimat.phoneguard.launcher

import io.github.durkimat.phoneguard.calm.CalmGuard
import org.junit.Assert.assertEquals
import org.junit.Test

class LookShownTest {
    private val calm = Look("calm", "inter", "list")

    @Test fun screensOutsideTheLauncherFollowItsFallback() {
        assertEquals(Themes.DEFAULT, Look.shown(calm, CalmGuard("1", CalmGuard.LIMIT)).theme)
        assertEquals("calm", Look.shown(calm, CalmGuard("1", CalmGuard.LIMIT - 1)).theme)
        assertEquals("calm", Look.shown(calm, CalmGuard("1")).theme)
        val other = Look(Themes.DEFAULT, "inter", "list")
        assertEquals(other, Look.shown(other, CalmGuard("1", CalmGuard.LIMIT)))
    }
}

class CalmGuardRestartTest {
    @Test fun onlyCrashesAddUp() {
        var g = CalmGuard("1")
        repeat(5) { g = g.sinceLast(crashed = false).started() } // restarts cut short, nothing crashed
        assertEquals(1, g.strikes)
        repeat(2) { g = g.sinceLast(crashed = true).started() }
        assertEquals(CalmGuard.LIMIT, g.strikes)
        assertEquals(true, g.sinceLast(crashed = false).blocked) // once standing down it stays down
    }
}
