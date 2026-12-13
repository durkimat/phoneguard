package io.github.durkimat.phoneguard.launcher

import io.github.durkimat.phoneguard.core.MusicLibrary
import io.github.durkimat.phoneguard.core.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The songs copied to the phone: the Music menu row, the library screens, playing, deleting and the USB message. */
class LocalMusicFlowTest {
    private val songs = listOf(
        Track(1, "Beta", "Zed", "Two", listOf("Trip"), "b.mp3"),
        Track(2, "Alpha", "Amy", "One", emptyList(), "a.mp3"),
    )

    private fun model() = LauncherModel(listOf(MenuItem(MUSIC_PKG, "Music")))
    private fun LauncherModel.press(k: Key, d: Int = -1) = onKey(k, d)

    /** Home, Menu, Music, "My music". */
    private fun openMine(m: LauncherModel): Action {
        m.press(Key.OK); m.press(Key.OK)
        assertEquals(Screen.MUSICMENU, m.screen)
        repeat(m.rows.indexOf(MY_MUSIC)) { m.press(Key.DOWN) }
        return m.press(Key.OK)
    }

    private fun opened(): LauncherModel = model().also { openMine(it); it.libraryRead(MusicLibrary(songs), 2_000_000_000L) }

    private fun LauncherModel.choose(row: String): Action { repeat(rows.indexOf(row) - selected) { press(Key.DOWN) }; return press(Key.OK) }

    @Test fun openingAsksForTheList() {
        val m = model()
        assertEquals(Action.LocalLoad, openMine(m))
        assertEquals(Screen.LOCAL, m.screen)
        assertEquals("Looking...", m.localHint())
    }

    @Test fun emptyPhoneOffersOnlyCopying() {
        val m = model(); openMine(m); m.libraryRead(MusicLibrary(), 2_000_000_000L)
        assertEquals(listOf("Copy music (USB)"), m.rows)
        assertEquals("No songs yet, 2.0 GB free", m.localHint())
        m.press(Key.OK)
        assertEquals(Action.UsbTransfer, m.press(Key.OK)) // the message, then Android's USB screen
    }

    @Test fun byArtistThenPlay() {
        val m = opened()
        m.choose("Artists"); assertEquals(listOf("Amy", "Zed"), m.rows)
        m.press(Key.DOWN); m.press(Key.OK)
        val a = m.press(Key.OK) as Action.LocalPlay
        assertEquals(listOf("Beta"), a.songs.map { it.title })
        assertEquals("Artist: Zed", a.from)
        assertEquals(Screen.MUSIC, m.screen); assertEquals(Provider.LOCAL, m.provider); assertEquals(MY_MUSIC, m.title)
    }

    @Test fun shuffleAll() {
        val m = opened()
        val a = m.choose("Shuffle all") as Action.LocalPlay
        assertEquals(2, a.songs.size); assertTrue(a.shuffle)
    }

    @Test fun leftKeyDeletesTheHighlightedSong() {
        val m = opened()
        m.choose("All songs")
        assertEquals("Delete" to "Back", m.softKeys)
        assertEquals(2L, (m.press(Key.SOFT_LEFT) as Action.LocalDelete).track.id) // Alpha is first
        m.libraryRead(MusicLibrary(songs.take(1)), 0)
        assertEquals(listOf("Beta"), m.rows)
    }

    @Test fun aModeThatDoesNotAllowItHidesTheRow() {
        val m = model(); m.localOn = false
        m.press(Key.OK); m.press(Key.OK)
        assertTrue(MY_MUSIC !in m.rows)
    }
}
