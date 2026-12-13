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

    private fun under(m: LauncherModel, heading: String) = m.crossGroups.first { it.name == heading }.entries.map { m.rows[it] }

    @Test fun theCrossMenuListsWhatIsInsideTheMenusUnderItsHeadings() {
        val m = menu("cross"); assertEquals(Layout.CROSS, m.layout)
        assertEquals(listOf("Talk", "Media", "Day", "Phone"), m.crossGroups.map { it.name })
        assertEquals(listOf("Dial a number", "Call log", "Texts", "Write message"), under(m, "Talk"))
        assertEquals(listOf("Internet Radio", "Spotify", "My music", "Camera"), under(m, "Media"))
        assertEquals(listOf("Calendar", "Alarms", "Timer", "Stopwatch"), under(m, "Day"))
        assertEquals(listOf("Sound", "Look", "Connections", "This phone"), under(m, "Phone"))
        assertEquals(m.rows.indices.toList(), m.crossGroups.flatMap { it.entries }) // every row is under one heading, in order
    }

    @Test fun extrasAreListedAndNotJustTheWordExtras() {
        val items = listOf(MenuItem(EXTRAS_PKG, "Extras"))
        val m = LauncherModel(items); m.extrasMenu = listOf(MenuItem(GAMES_PKG, "Classic Games"), MenuItem(CALC_PKG, "Calculator"), MenuItem(GALLERY_PKG, "Gallery"), MenuItem("a.maps", "Maps"))
        m.theme = "calm"; m.style = Style(calmMenu = "cross"); m.onKey(Key.OK)
        assertEquals(listOf("Gallery"), under(m, "Media")); assertEquals(listOf("Classic Games", "Calculator", "Maps"), under(m, "Extras"))
        assertFalse("Extras" in m.rows)
    }

    @Test fun theCrossMenuMovesWithinAHeadingAndBackReturnsToTheSameEntry() {
        val m = menu("cross")
        val talk = m.crossGroups[0].entries
        repeat(talk.size) { m.onKey(Key.DOWN) }; assertEquals(talk[0], m.selected) // wraps within the heading
        m.onKey(Key.UP); assertEquals(talk.last(), m.selected)
        repeat(9) { m.onKey(Key.RIGHT) }; assertTrue(m.selected in m.crossGroups.last().entries)
        m.onKey(Key.DOWN); assertEquals("Look", m.rows[m.selected]); val at = m.selected
        m.onKey(Key.OK); assertEquals(Screen.LOOK, m.screen); assertEquals(Layout.LIST, m.layout); assertTrue(m.menuStyled) // the menu behind keeps the style
        m.onKey(Key.LEFT); assertEquals(Screen.MENU, m.screen); assertEquals(at, m.selected)
        repeat(9) { m.onKey(Key.LEFT) }; assertEquals(talk[0], m.selected); assertEquals(Screen.MENU, m.screen)
    }

    @Test fun theMenusBehindTheMainMenuKeepTheChosenStyleAndASimpleListIsPlain() {
        for ((style, layout, styled) in listOf(Triple("cards", Layout.CARDS, true), Triple("preview", Layout.LIST, true), Triple("list", Layout.LIST, false))) {
            val m = menu(style); assertEquals(style, layout, m.layout); assertEquals(style, styled, m.menuStyled)
            m.onKey(Key.DIGIT, 6); assertEquals(Screen.SETTINGS, m.screen); assertEquals(style, layout, m.layout); assertEquals(style, styled, m.menuStyled)
            if (layout == Layout.CARDS) { m.onKey(Key.RIGHT); assertEquals(1, m.selected); m.onKey(Key.OK); assertEquals(Screen.LOOK, m.screen); m.onKey(Key.SOFT_RIGHT); assertEquals(Screen.SETTINGS, m.screen) }
            else { m.onKey(Key.DOWN); m.onKey(Key.RIGHT); assertEquals(Screen.LOOK, m.screen); m.onKey(Key.LEFT); assertEquals(Screen.SETTINGS, m.screen) }
        }
        val m = menu("cards"); m.theme = "green"; m.onKey(Key.DIGIT, 6); assertEquals(Layout.LIST, m.layout); assertFalse(m.menuStyled) // other themes are as they were
    }

    @Test fun theLeftArrowLeavesAnEmptyDialPadButNeverLosesANumber() {
        val m = menu("preview"); m.onKey(Key.OK); assertEquals(Screen.DIAL, m.screen)
        m.onKey(Key.LEFT); assertEquals(Screen.MENU, m.screen)
        m.onKey(Key.OK); m.onKey(Key.DIGIT, 7); m.onKey(Key.LEFT); assertEquals(Screen.DIAL, m.screen); assertEquals("7", m.dialNumber)
    }

    @Test fun calmCardsHasItsOwnSettingsAndTheOthersKeepTheirs() {
        val m = LauncherModel(listOf(MenuItem(SETTINGS_PKG, "Settings")))
        m.theme = "calm"; m.onKey(Key.OK); m.onKey(Key.OK); m.onKey(Key.DIGIT, 2); assertEquals(Screen.LOOK, m.screen)
        m.onKey(Key.DIGIT, 4); assertEquals(listOf("Wallpaper: Dusk", "Highlight: Main colour", "Transition: Slide", "Motion: Full", "Cover art: Card"), m.rows)
        m.onKey(Key.OK); assertTrue(m.rows.last() == "One of your photos...")
        assertEquals(Action.PickWallpaper, m.onKey(Key.DIGIT, m.rows.size))
        assertEquals(Screen.APPEARANCE, m.screen)
        m.onKey(Key.SOFT_RIGHT); m.onKey(Key.DIGIT, 3); assertEquals(listOf("Peek cards *", "List and preview", "Cross menu", "Simple list"), m.rows)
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

class HomeCardsTest {
    @Test fun theBoxesOnHomeHaveOneGapBetweenThemAndFitBetweenTheBars() {
        val boxes = HomeCards.inOrder.map { HomeCards.of(it) }
        boxes.zipWithNext { above, below -> assertEquals(HomeCards.GAP, below.first - above.second, .01f) }
        assertTrue(boxes.first().first >= 46f && boxes.last().second <= 576f - 8f) // room for the shift
    }

    @Test fun theWordsOverALargeCoverStayReadableOnAnyPicture() {
        for (wall in listOf(-0x1, 0xFF000000.toInt(), 0xFFE3877A.toInt(), 0xFF2060D0.toInt())) {
            val p = CalmPlan.make(IntArray(Glass.W * Glass.H) { wall })
            for (under in listOf(-0x1, 0xFF000000.toInt())) {
                val behind = Glass.mix(under, p.paper, CalmChrome.SCRIM_ALPHA / 255f)
                val got = Glass.contrast(Glass.luminance(p.ink), Glass.luminance(behind))
                assertTrue("$got", got >= 4.5)
            }
        }
    }
}
