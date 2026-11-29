package io.github.durkimat.phoneguard.music

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class ArtRulesTest {
    private val a = "00000000-0000-0000-0000-00000000000a"; private val b = "00000000-0000-0000-0000-00000000000b"; private val c = "00000000-0000-0000-0000-00000000000c"

    @Test fun onlyWhatIsClearlyASongIsLookedUp() {
        assertEquals(ArtRules.Song("The Band", "Paper Boats"), ArtRules.radioSong("Paper Boats", "The Band", "Harbour FM"))
        assertEquals(ArtRules.Song("The Band", "Paper Boats"), ArtRules.radioSong("The Band - Paper Boats (Radio Edit)", "", "Harbour FM"))
        assertEquals(ArtRules.Song("Ab", "Cd"), ArtRules.radioSong("Cd", "Ab feat. Someone", "x"))
        assertNull(ArtRules.radioSong("Harbour FM", "", "Harbour FM"))
        assertNull(ArtRules.radioSong("The Breakfast Show with Sam", "", "Harbour FM"))
        assertNull(ArtRules.radioSong("One - two - three", "", "x"))
        assertNull(ArtRules.radioSong("Harbour FM - the best music", "", "Harbour FM"))
        assertNull(ArtRules.radioSong("Visit www.example.org - now", "", "x"))
    }

    @Test fun theSearchQuotesNamesAndLeavesOutLiveAndCompilations() {
        val q = URLDecoder.decode(ArtRules.searchUrl(ArtRules.Song("AC/DC", "Say \"Yes\"")), "UTF-8")
        assertTrue(q, q.contains("recording:\"Say \\\"Yes\\\"\"") && q.contains("artist:\"AC/DC\"") && q.contains("NOT secondarytype:(live OR compilation)"))
    }

    @Test fun recordsAreOfficialCloseMatchesAlbumsFirstThenOldest() {
        fun rel(id: String, type: String, date: String, status: String = "Official", special: String = "") =
            """{"status":"$status","date":"$date","release-group":{"id":"$id","primary-type":"$type"$special}}"""
        val answer = """{"recordings":[
            {"score":100,"releases":[${rel(c, "Single", "1999")}, ${rel(b, "Album", "2005")}, ${rel(a, "Album", "2000")}, ${rel("00000000-0000-0000-0000-00000000000d", "Album", "1990", "Bootleg")}]},
            {"score":60,"releases":[${rel("00000000-0000-0000-0000-00000000000e", "Album", "1980")}]},
            {"score":95,"releases":[${rel(a, "Album", "2000")}, ${rel("not-an-id/../x", "Album", "1970")}]}]}"""
        assertEquals(listOf(a, b, c), ArtRules.records(answer))
        assertEquals(emptyList<String>(), ArtRules.records("""{"recordings":[]}"""))
    }

    @Test fun aSongsOwnAlbumComesBeforeACollectionAndAOneOffDisc() {
        fun rel(id: String, date: String, by: String) = """{"status":"Official","date":"$date","artist-credit":[{"name":"$by"}],"release-group":{"id":"$id","primary-type":"Album"}}"""
        val answer = """{"recordings":[{"score":100,"releases":[${rel(a, "1999", "Various Artists")}, ${rel(b, "2000", "The Band")}, ${rel(c, "2001", "The Band")}, ${rel(c, "2002", "The Band")}]}]}"""
        assertEquals(listOf(c, b, a), ArtRules.records(answer))
    }

    @Test fun onlyMusicBrainzIsGivenTheContact() {
        assertTrue(ArtRules.agentFor(ArtRules.searchUrl(ArtRules.Song("a", "b"))).contains("github.com/durkimat/phoneguard"))
        for (other in listOf(ArtRules.coverUrl(a), "https://all.api.radio-browser.info/json/stations/byurl?url=x", "https://i.scdn.co/image/x", "https://musicbrainz.org.example.com/x", "https://example.com/?u=https://musicbrainz.org/"))
            assertEquals(other, ArtRules.AGENT, ArtRules.agentFor(other))
    }

    @Test fun theSpotifyPictureNearTheSizeWantedIsTaken() {
        val images = JSONArray("""[{"url":"https://i/640","width":640},{"url":"https://i/300","width":300},{"url":"https://i/64","width":64}]""")
        assertEquals("https://i/300", ArtRules.spotifyImage(images)); assertEquals("https://i/640", ArtRules.spotifyImage(images, 500))
        assertEquals("https://i/640", ArtRules.spotifyImage(images, 900)); assertEquals("", ArtRules.spotifyImage(null))
    }

    @Test fun aStationsLogoIsTakenOverHttpsAndNeverADrawingWeCannotRead() {
        assertEquals("https://x/logo.png", ArtRules.logo("""[{"favicon":""},{"favicon":"https://x/a.svg?v=1"},{"favicon":"http://x/logo.png"}]"""))
        assertEquals("", ArtRules.logo("[]"))
    }
}
