package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the D-pad's Left and Right mean (docs/navigation-rules.md, "The keys"). */
class ArrowsTest {
    private fun model() = LauncherModel(listOf(MenuItem("p.phone", "Phone"), MenuItem("p.msg", "Messages")))

    @Test fun eachRoleTurnsTheArrowsIntoOneThing() {
        assertEquals(Key.OK, Arrows.translate(Key.RIGHT, ArrowRole.LIST)); assertEquals(Key.SOFT_RIGHT, Arrows.translate(Key.LEFT, ArrowRole.LIST))
        assertNull(Arrows.translate(Key.RIGHT, ArrowRole.BACK_ONLY)); assertEquals(Key.SOFT_RIGHT, Arrows.translate(Key.LEFT, ArrowRole.BACK_ONLY))
        assertEquals(Key.RIGHT, Arrows.translate(Key.RIGHT, ArrowRole.OWN)); assertEquals(Key.LEFT, Arrows.translate(Key.LEFT, ArrowRole.OWN))
        assertNull(Arrows.translate(Key.RIGHT, ArrowRole.NONE)); assertNull(Arrows.translate(Key.LEFT, ArrowRole.NONE))
        for (role in ArrowRole.values()) for (k in listOf(Key.OK, Key.UP, Key.DOWN, Key.SOFT_LEFT, Key.SOFT_RIGHT, Key.END)) assertEquals(k, Arrows.translate(k, role))
    }

    @Test fun inTheMenuRightOpensAndLeftGoesBack() {
        val m = model(); m.onKey(Key.OK); assertEquals(Screen.MENU, m.screen)
        assertEquals(ArrowRole.LIST, m.arrowRole)
        m.onKey(Key.DOWN); assertEquals(Action.Launch("p.msg"), m.onKey(Key.RIGHT))
        m.onKey(Key.LEFT); assertEquals(Screen.HOME, m.screen)
    }

    @Test fun aPlainHomeIgnoresBoth() {
        val m = model(); assertEquals(ArrowRole.NONE, m.arrowRole)
        assertEquals(Action.None, m.onKey(Key.LEFT)); assertEquals(Action.None, m.onKey(Key.RIGHT)); assertEquals(Screen.HOME, m.screen)
    }

    @Test fun aSidewaysPressNeverSwitchesThePhoneOff() {
        val m = model(); m.openPowerMenu(); assertEquals(Screen.POWERMENU, m.screen)
        assertEquals(Action.None, m.onKey(Key.RIGHT))
        assertEquals(Action.PowerClose, m.onKey(Key.LEFT))
    }
}
