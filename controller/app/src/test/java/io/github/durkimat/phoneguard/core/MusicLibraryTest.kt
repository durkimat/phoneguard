package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.core.MusicLibrary.Companion.track
import io.github.durkimat.phoneguard.core.MusicLibrary.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicLibraryTest {
    @Test fun tagsAreUsedWhenThereAreSome() {
        val t = track(1, "Music/", "x.mp3", "Paper Boats", "The Example Band", "Harbour", 3)
        assertEquals(listOf("Paper Boats", "The Example Band", "Harbour"), listOf(t.title, t.artist, t.album))
        assertEquals(3, t.number)
    }

    @Test fun foldersAndFileNameFillTheGaps() {
        val t = track(1, "Music/Some Band/First Album/", "02 - Second Song.mp3", "02 - Second Song", "<unknown>", "<unknown>")
        assertEquals(listOf("Second Song", "Some Band", "First Album"), listOf(t.title, t.artist, t.album))
        assertEquals(2, t.number)
        assertEquals(listOf("Some Band", "First Album"), t.folders)
    }

    @Test fun artistAndTitleFromTheFileName() {
        val t = track(1, "Music/", "A Singer - A Song.m4a", "A Singer - A Song", "<unknown>", "Music")
        assertEquals(listOf("A Song", "A Singer", MusicLibrary.UNKNOWN_ALBUM), listOf(t.title, t.artist, t.album))
    }

    @Test fun aNumberThatIsPartOfTheNameStays() {
        assertEquals("99 Red Balloons", track(1, "Music/", "99 Red Balloons.mp3", null, null, null).title)
    }

    @Test fun grouping() {
        val lib = MusicLibrary(listOf(
            track(1, "Music/Trip/", "b.mp3", "Beta", "zed", "Two", 2),
            track(2, "Music/Trip/", "a.mp3", "Gamma", "Amy", "Two", 1),
            track(3, "Music/", "c.mp3", "alpha", "amy", "One", 1),
        ))
        assertEquals(listOf("alpha", "Beta", "Gamma"), lib.allSongs.map { it.title })
        assertEquals(2, lib.names(Kind.ARTISTS).size)
        assertEquals(listOf("alpha", "Gamma"), lib.songs(Kind.ARTISTS, "AMY").map { it.title })
        assertEquals(listOf("Gamma", "Beta"), lib.songs(Kind.ALBUMS, "Two").map { it.title })
        assertEquals(listOf("Trip"), lib.names(Kind.PLAYLISTS))
        assertEquals(listOf("Gamma", "Beta"), lib.songs(Kind.PLAYLISTS, "Trip").map { it.title })
    }

    @Test fun letterJump() {
        val names = listOf("Abba", "Air", "Blur", "Cure", "Cult")
        assertEquals(2, MusicLibrary.jump(names, 0, 1))
        assertEquals(0, MusicLibrary.jump(names, 4, 1))
        assertEquals(2, MusicLibrary.jump(names, 3, -1))
        assertEquals(3, MusicLibrary.jump(names, 0, -1))
    }

    @Test fun summary() {
        assertEquals("1 song, 3.2 GB free", MusicLibrary.summary(1, 3_200_000_000L))
        assertEquals("12 songs, 740 MB free", MusicLibrary.summary(12, 740_000_000L))
    }
}
