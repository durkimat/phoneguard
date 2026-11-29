package io.github.durkimat.phoneguard.calm

import io.github.durkimat.phoneguard.launcher.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalmTest {
    @Test fun threeStartsThatDoNotLastBlockTheThemeAndAHealthyRunClearsThem() {
        var g = CalmGuard("1")
        repeat(2) { g = g.started() }; assertFalse(g.blocked)
        assertEquals(0, g.healthy().strikes)
        g = g.started(); assertTrue(g.blocked)
        assertTrue(g.healthy().blocked) // once blocked, only a choice or an update gives it another go
        assertFalse(g.chosenAgain().blocked); assertFalse(g.forVersion("2").blocked); assertTrue(g.forVersion("1").blocked)
        assertTrue(CalmGuard("1").failed().blocked)
    }

    private fun menu(style: String): LauncherModel {
        val items = listOf(MenuItem("d", "Phone"), MenuItem("m", "Messages"), MenuItem(CALENDAR_PKG, "Calendar"), MenuItem(MUSIC_PKG, "Music"), MenuItem(CLOCK_PKG, "Clock"), MenuItem(SETTINGS_PKG, "Settings"), MenuItem(CAMERA_PKG, "Camera"))
        val m = LauncherModel(items, messagesApp = "m", dialerApp = "d")
        m.theme = "calm"; m.style = Style(calmMenu = style); m.onKey(Key.OK); assertEquals(Screen.MENU, m.screen)
        return m
    }

    @Test fun peekCardsMoveSidewaysAndStopAtEachEnd() {
        val m = menu("cards"); assertEquals(Layout.CARDS, m.layout)
        m.onKey(Key.LEFT); assertEquals(0, m.selected)
        m.onKey(Key.RIGHT); m.onKey(Key.DOWN); assertEquals(2, m.selected)
        repeat(20) { m.onKey(Key.RIGHT) }; assertEquals(m.items.size - 1, m.selected)
        m.onKey(Key.SOFT_RIGHT); assertEquals(Screen.HOME, m.screen)
    }

    @Test fun theListWithPreviewIsAnOrdinaryList() {
        val m = menu("preview"); assertEquals(Layout.LIST, m.layout)
        m.onKey(Key.LEFT); assertEquals(Screen.HOME, m.screen)
    }

    @Test fun theCrossMenuChangesHeadingSidewaysAndWrapsWithinOne() {
        val m = menu("cross"); assertEquals(Layout.CROSS, m.layout)
        assertEquals(listOf("Talk", "Media", "Day", "Phone"), m.crossGroups.map { it.name })
        assertEquals(m.items.indices.toSet(), m.crossGroups.flatMap { it.entries }.toSet()) // every entry is somewhere
        val talk = m.crossGroups[0].entries
        m.onKey(Key.DOWN); assertEquals(talk[1], m.selected); m.onKey(Key.DOWN); assertEquals(talk[0], m.selected)
        m.onKey(Key.RIGHT); assertEquals(m.crossGroups[1].entries[0], m.selected)
        repeat(9) { m.onKey(Key.RIGHT) }; assertTrue(m.selected in m.crossGroups.last().entries)
        repeat(9) { m.onKey(Key.LEFT) }; assertEquals(talk[0], m.selected); assertEquals(Screen.MENU, m.screen)
    }

    @Test fun calmCardsHasItsOwnSettingsAndTheOthersKeepTheirs() {
        val m = LauncherModel(listOf(MenuItem(SETTINGS_PKG, "Settings")))
        m.theme = "calm"; m.onKey(Key.OK); m.onKey(Key.OK); m.onKey(Key.DIGIT, 2); assertEquals(Screen.LOOK, m.screen)
        m.onKey(Key.DIGIT, 4); assertEquals(listOf("Wallpaper: Dusk", "Highlight: Main colour", "Transition: Slide", "Motion: Full"), m.rows)
        m.onKey(Key.OK); assertTrue(m.rows.last() == "One of your photos...")
        assertEquals(Action.PickWallpaper, m.onKey(Key.DIGIT, m.rows.size))
        assertEquals(Screen.APPEARANCE, m.screen)
        m.onKey(Key.SOFT_RIGHT); m.onKey(Key.DIGIT, 3); assertEquals(listOf("Peek cards *", "List and preview", "Cross menu"), m.rows)
        assertEquals(Action.SaveOption("calm_menu", "cross"), m.onKey(Key.DIGIT, 3))
        assertFalse(CalmChoices.keys.any { it in Choices.keys }) // not offered to a parent
    }
}

class WallCropTest {
    @Test fun thePhotoAlwaysFillsTheScreenHoweverItIsMovedOrZoomed() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 200 to 200, 480 to 640)) {
            val c = WallCrop(w, h)
            fun filled() = c.x <= .01f && c.y <= .01f && c.x + w * c.scale >= Glass.W - .01f && c.y + h * c.scale >= Glass.H - .01f
            assertTrue(filled())
            for (k in listOf(Key.LEFT, Key.UP, Key.POUND, Key.RIGHT, Key.DOWN, Key.STAR)) {
                repeat(if (k == Key.POUND || k == Key.STAR) 9 else 60) { c.onKey(k) }; assertTrue("$w x $h after $k", filled())
            }
            assertEquals(1f, c.zoom, .001f)
        }
    }

    @Test fun aWidePhotoMovesSidewaysOnly() {
        val c = WallCrop(4000, 3000)
        assertTrue(c.onKey(Key.RIGHT)); assertFalse(c.onKey(Key.DOWN))
    }
}
