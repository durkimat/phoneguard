package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    private val description = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>Attic</friendlyName><UDN>uuid:1</UDN>
        <serviceList><service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><controlURL>/cm</controlURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType><controlURL>/ctl/dir</controlURL></service></serviceList></device></root>"""

    private fun answer(didl: String, returned: Int = 2, total: Int = 2) =
        """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><Result>""" +
            didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</Result><NumberReturned>$returned</NumberReturned><TotalMatches>$total</TotalMatches></u:BrowseResponse></s:Body></s:Envelope>"

    private val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
        <container id="7"><dc:title>Road trip</dc:title><upnp:class>object.container.playlistContainer</upnp:class></container>
        <item id="9"><dc:title>Paper Boats</dc:title><upnp:class>object.item.audioItem.musicTrack</upnp:class><upnp:artist>The Band</upnp:artist><upnp:album>Harbour</upnp:album><upnp:originalTrackNumber>3</upnp:originalTrackNumber>
          <res protocolInfo="http-get:*:audio/mpeg:DLNA.ORG_CI=1" size="10">http://192.168.1.5/t/9.mp3</res>
          <res protocolInfo="http-get:*:audio/flac:*" size="3000" duration="0:03:25.500">http://192.168.1.5/f/9.flac</res></item>
        <item id="10"><dc:title>Holiday</dc:title><upnp:class>object.item.imageItem.photo</upnp:class><res protocolInfo="http-get:*:image/jpeg:*">http://192.168.1.5/p.jpg</res></item>
        <item id="11"><dc:title>Old</dc:title><upnp:class>object.item.audioItem</upnp:class><res protocolInfo="http-get:*:audio/x-ms-wma:*">http://192.168.1.5/o.wma</res></item></DIDL-Lite>"""

    @Test fun aServerIsReadFromItsDescription() {
        assertEquals(DlnaServer("uuid:1", "Attic", "http://192.168.1.5:8200/ctl/dir"), Dlna.server(description, "http://192.168.1.5:8200/desc.xml"))
        assertNull(Dlna.server(description.replace("ContentDirectory", "Other"), "http://192.168.1.5/d"))
    }

    @Test fun aReplyToTheSearchGivesTheAddress() {
        assertEquals("http://192.168.1.5:8200/desc.xml", Dlna.location("HTTP/1.1 200 OK\r\nST: x\r\nLOCATION: http://192.168.1.5:8200/desc.xml\r\n\r\n"))
    }

    @Test fun aFolderListsFoldersAndSongsItCanPlay() {
        val p = Dlna.page(answer(didl, 4, 4))
        assertEquals(listOf("Road trip", "Paper Boats"), p.items.map { it.title })
        assertTrue(p.items[0].folder && p.items[0].playlist)
        val song = p.items[1]
        assertEquals("http://192.168.1.5/f/9.flac", song.url) // the file itself, not the converted copy
        assertEquals(listOf(3000L, 205500L, 3L), listOf(song.size, song.durationMs, song.number.toLong()))
        assertEquals(4, p.total)
    }

    @Test fun onlyHomeAddresses() {
        for (ok in listOf("http://192.168.1.5:8200/a", "http://10.0.2.2/a", "http://172.20.0.3/a", "http://169.254.1.1/a", "http://[fd00::5]/a")) assertTrue(ok, Dlna.homeAddress(ok))
        for (bad in listOf("http://8.8.8.8/a", "http://example.com/a", "file:///sdcard/a", "http://172.32.0.1/a", "not a url", "http://127.0.0.1/a")) assertFalse(bad, Dlna.homeAddress(bad))
    }

    @Test fun whereACopyGoes() {
        val song = DlnaItem("1", "What? / Now", folder = false, artist = "A: B", mime = "audio/x-flac")
        assertEquals("Music/" to "A B - What Now.flac", Dlna.copyPath(song, ""))
        assertEquals("Music/Road trip/" to "A B - What Now.flac", Dlna.copyPath(song, "Road trip"))
        assertEquals("Music/" to "Song.mp3", Dlna.copyPath(DlnaItem("1", "..", folder = false, mime = "audio/mpeg"), "/"))
    }

    @Test fun theSearchForAFolderIsEscaped() { assertTrue("<ObjectID>a&amp;&lt;b</ObjectID>" in Dlna.browse("a&<b", 0, 10)) }
}
