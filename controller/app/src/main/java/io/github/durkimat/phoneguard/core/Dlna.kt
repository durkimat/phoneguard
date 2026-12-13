package io.github.durkimat.phoneguard.core

import org.w3c.dom.Element
import java.net.InetAddress
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/** A media server found on the home network: its name and where its list of folders is asked for. */
data class DlnaServer(val id: String, val name: String, val control: String)

/** A folder ([folder] true) or a song on a server. [url] is where a song's file is; [mime] its type. */
data class DlnaItem(
    val id: String, val title: String, val folder: Boolean, val playlist: Boolean = false,
    val artist: String = "", val album: String = "", val url: String = "", val mime: String = "",
    val size: Long = 0, val durationMs: Long = 0, val number: Int = 0,
)

data class DlnaPage(val items: List<DlnaItem>, val returned: Int, val total: Int)

/**
 * The parts of DLNA/UPnP the phone needs, with no Android and no network in them: finding a server, reading what it says about
 * itself, asking for a folder and reading the answer. [io.github.durkimat.phoneguard.music.HomeLibrary] does the talking.
 */
object Dlna {
    const val SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1"

    /** The search sent to the network: "media servers, answer within two seconds". */
    val search = listOf("M-SEARCH * HTTP/1.1", "HOST: 239.255.255.250:1900", "MAN: \"ssdp:discover\"", "MX: 2",
        "ST: urn:schemas-upnp-org:device:MediaServer:1", "", "").joinToString("\r\n")

    /** Where a server that answered describes itself. */
    fun location(reply: String): String? = reply.lineSequence().firstOrNull { it.startsWith("location:", true) }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }

    private val types = mapOf("audio/mpeg" to "mp3", "audio/mp3" to "mp3", "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/m4a" to "m4a", "audio/aac" to "aac", "audio/x-aac" to "aac", "audio/vnd.dlna.adts" to "aac",
        "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/ogg" to "ogg", "audio/x-ogg" to "ogg", "application/ogg" to "ogg", "audio/wav" to "wav", "audio/x-wav" to "wav")

    fun extension(mime: String): String? = types[mime.lowercase().substringBefore(';').trim()]

    /**
     * The phone only talks to addresses inside a home network: a server cannot send it out to the internet. [host] must be
     * written as a number (192.168.x.x and the like), which is how servers give their addresses, so no name is looked up.
     */
    fun homeAddress(url: String): Boolean = try {
        val u = URI(url)
        val host = u.host.orEmpty().removePrefix("[").removeSuffix("]")
        if (u.scheme !in listOf("http", "https") || !(host.matches(Regex("[0-9.]+")) || ':' in host)) false
        else InetAddress.getByName(host).let { it.isSiteLocalAddress || it.isLinkLocalAddress || (it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc) }
    } catch (_: Exception) { false }

    private fun parse(xml: String): Element {
        require(!xml.contains("<!DOCTYPE", true)) { "not accepted" } // no entity tricks
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return f.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
    }

    private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.text(name: String): String = all(name).firstOrNull()?.textContent?.trim().orEmpty()

    /** The server described at [location], or null when it has no folders to offer. */
    fun server(xml: String, location: String): DlnaServer? {
        val root = parse(xml)
        val service = root.all("service").firstOrNull { it.text("serviceType").startsWith(SERVICE.dropLast(1)) } ?: return null
        val base = root.text("URLBase").ifEmpty { location }
        val control = try { URI(base).resolve(service.text("controlURL")).toString() } catch (_: Exception) { return null }
        return DlnaServer(root.text("UDN").ifEmpty { control }, root.text("friendlyName").ifEmpty { "Media server" }, control)
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** The request for what is in folder [id] ("0" is the top), [count] entries from [start]. */
    fun browse(id: String, start: Int, count: Int): String =
        """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:Browse xmlns:u="$SERVICE">""" +
            "<ObjectID>${escape(id)}</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter><StartingIndex>$start</StartingIndex><RequestedCount>$count</RequestedCount><SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>"

    /** "0:03:25.000" in milliseconds. */
    fun duration(text: String): Long = try {
        val p = text.trim().split(':').map { it.toDouble() }
        if (p.size == 3) ((p[0] * 3600 + p[1] * 60 + p[2]) * 1000).toLong() else 0L
    } catch (_: Exception) { 0L }

    /** The answer to [browse]: folders, then the songs the phone can play. Pictures, films and formats it cannot play are left out. */
    fun page(response: String): DlnaPage {
        val root = parse(response)
        val result = root.text("Result")
        val returned = root.text("NumberReturned").toIntOrNull() ?: 0
        val total = root.text("TotalMatches").toIntOrNull() ?: 0
        if (result.isEmpty()) return DlnaPage(emptyList(), returned, total)
        val list = parse(result)
        val children = list.childNodes.let { l -> (0 until l.length).mapNotNull { l.item(it) as? Element } }
        val items = children.mapNotNull { e ->
            val id = e.getAttribute("id"); val title = e.text("title")
            val kind = e.text("class")
            if (e.localName == "container") DlnaItem(id, title.ifEmpty { "Folder" }, folder = true, playlist = "playlist" in kind.lowercase())
            else {
                if (kind.isNotEmpty() && !kind.startsWith("object.item.audioItem")) return@mapNotNull null
                // the file as it is, in preference to a copy the server converts on the way (DLNA.ORG_CI=1)
                val res = e.all("res").filter { extension(it.getAttribute("protocolInfo").split(':').getOrNull(2).orEmpty()) != null && it.textContent.isNotBlank() }
                    .sortedBy { if ("DLNA.ORG_CI=1" in it.getAttribute("protocolInfo")) 1 else 0 }.firstOrNull() ?: return@mapNotNull null
                DlnaItem(id, title.ifEmpty { "Song" }, folder = false,
                    artist = e.text("artist").ifEmpty { e.text("creator") }, album = e.text("album"),
                    url = res.textContent.trim(), mime = res.getAttribute("protocolInfo").split(':')[2],
                    size = res.getAttribute("size").toLongOrNull() ?: 0L, durationMs = duration(res.getAttribute("duration")),
                    number = e.text("originalTrackNumber").toIntOrNull() ?: 0)
            }
        }
        return DlnaPage(items, returned, total)
    }

    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80)

    /**
     * Where a copied song goes. Songs from a playlist sit in a folder of its name, so My music shows the playlist; anything else
     * goes straight into Music, where the tags in the file (or "Artist - Title") group it.
     */
    fun copyPath(item: DlnaItem, playlist: String): Pair<String, String> {
        val name = listOf(safe(item.artist), safe(item.title).ifEmpty { "Song" }).filter { it.isNotEmpty() }.joinToString(" - ")
        val folder = safe(playlist)
        return (if (folder.isEmpty()) "Music/" else "Music/$folder/") to name + "." + (extension(item.mime) ?: "mp3")
    }
}
