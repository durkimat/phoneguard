package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyHelpTest {
    private fun model() = LauncherModel(listOf(MenuItem(MUSIC_PKG, "Music")))

    @Test fun everyLineFitsAndEveryScreenSaysHowToGetBackToIt() {
        for (s in Screen.values()) for (role in ArrowRole.values()) for (radio in listOf(false, true)) {
            val lines = KeyHelp.lines(s, role, radio, anyStation = true)
            assertTrue("$s: $lines", lines.all { it.length <= 22 })
            assertEquals("Hold 0: this help", lines.last())
        }
    }

    @Test fun itOpensOverTheScreenAndBackReturns() {
        val m = model(); assertTrue(m.keysHelpOnHold)
        m.openKeysHelp(); assertEquals(Screen.KEYHELP, m.screen); assertEquals("Keys help", m.title)
        assertTrue(m.rows.contains("Hold right key: Music"))
        assertFalse(m.keysHelpOnHold)
        m.onKey(Key.LEFT); assertEquals(Screen.HOME, m.screen)
    }

    @Test fun holdingZeroIsLeftAloneWhereZeroIsTyped() {
        val m = model(); m.onKey(Key.DIGIT, 5); assertEquals(Screen.DIAL, m.screen); assertFalse(m.keysHelpOnHold)
    }

    @Test fun theOptionsMenuGivesTheHelpOfTheScreenItWasOpenedFrom() {
        val m = model(); m.spSignedIn = true; m.openMusicFromHome(); m.onKey(Key.DIGIT, 2) // playlists
        assertEquals(Screen.PLAYLISTS, m.screen)
        m.onKey(Key.SOFT_LEFT); m.onKey(Key.DIGIT, m.rows.indexOf("Keys help") + 1)
        assertEquals(Screen.KEYHELP, m.screen); assertTrue(m.rows.contains("#: download, or remove"))
        m.onKey(Key.SOFT_RIGHT); assertEquals(Screen.SPOTIFYMENU, m.screen)
    }
}
