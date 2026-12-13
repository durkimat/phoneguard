package io.github.durkimat.phoneguard.music

import android.content.ContentValues
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.core.Dlna
import io.github.durkimat.phoneguard.core.DlnaItem
import io.github.durkimat.phoneguard.core.DlnaServer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Music on a DLNA server at home (Plex, Jellyfin, a NAS): finding servers, reading their folders and copying songs to the
 * phone. Every address is checked to be inside the home network, and redirects are not followed. The calls here block.
 */
object HomeLibrary {
    private const val PAGE = 200
    /** As many entries as one folder shows. */
    const val MOST = 2000
    /** Room always left free on the phone. */
    private const val SPARE = 300_000_000L
    private const val BIGGEST_REPLY = 4_000_000

    /** Debug builds only: addresses to search besides the network's own, for testing against a server a phone cannot find. */
    @Volatile var extraTargets: List<String> = emptyList()

    fun servers(c: Context): List<DlnaServer> {
        val lock = try { c.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("phoneguard:dlna").apply { acquire() } } catch (_: Exception) { null }
        val found = LinkedHashSet<String>()
        try {
            DatagramSocket().use { s ->
                s.soTimeout = 500
                val ask = Dlna.search.toByteArray()
                for (target in listOf("239.255.255.250") + extraTargets) repeat(2) { try { s.send(DatagramPacket(ask, ask.size, InetAddress.getByName(target), 1900)) } catch (e: Exception) { Log.log(c, "home music: search ${e.javaClass.simpleName}") } }
                val until = System.currentTimeMillis() + 3000
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < until && found.size < 20) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: java.net.SocketTimeoutException) { continue }
                    Dlna.location(String(p.data, 0, p.length))?.takeIf { Dlna.homeAddress(it) }?.let { found.add(it) }
                }
            }
        } catch (e: Exception) { Log.log(c, "home music: search ${e.javaClass.simpleName}") } finally { try { lock?.release() } catch (_: Exception) { } }
        return found.mapNotNull { at ->
            try { Dlna.server(read(open(at)), at)?.takeIf { Dlna.homeAddress(it.control) } } catch (e: Exception) { Log.log(c, "home music: a server did not describe itself (${e.javaClass.simpleName})"); null }
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }

    private fun open(url: String): HttpURLConnection {
        require(Dlna.homeAddress(url)) { "not a home address" }
        return (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 5000; readTimeout = 15000; instanceFollowRedirects = false; setRequestProperty("User-Agent", "PhoneGuard") }
    }

    private fun read(conn: HttpURLConnection): String = try {
        if (conn.responseCode != 200) error("answer ${conn.responseCode}")
        val out = java.io.ByteArrayOutputStream()
        conn.inputStream.use { input -> val b = ByteArray(16384); while (true) { val n = input.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > BIGGEST_REPLY) error("answer too big") } }
        out.toString("UTF-8")
    } finally { conn.disconnect() }

    /** What is in folder [id] of [server]; null when the server did not answer. */
    fun folder(c: Context, server: DlnaServer, id: String): List<DlnaItem>? = try {
        val out = ArrayList<DlnaItem>()
        var start = 0
        do {
            val conn = open(server.control)
            conn.requestMethod = "POST"; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            conn.setRequestProperty("SOAPACTION", "\"${Dlna.SERVICE}#Browse\"")
            conn.outputStream.use { it.write(Dlna.browse(id, start, PAGE).toByteArray()) }
            val page = Dlna.page(read(conn))
            out.addAll(page.items)
            start += page.returned
        } while (page.returned > 0 && start < page.total && start < MOST)
        out.filter { it.folder || Dlna.homeAddress(it.url) }
    } catch (e: Exception) { Log.log(c, "home music: cannot read a folder (${e.javaClass.simpleName})"); null }

    // ---- copying ---------------------------------------------------------------------------------

    @Volatile var copying = false
        private set
    /** "Copying 3 of 12" while it runs, then how it ended. */
    @Volatile var progress = ""
        private set
    @Volatile private var stopped = false

    fun stopCopy() { if (copying) stopped = true }

    /** Copies a song, or everything in a folder, into Music. [changed] is called (on the main thread) as it goes. */
    @Synchronized fun copy(c: Context, server: DlnaServer, what: DlnaItem, changed: () -> Unit) {
        if (copying) return
        copying = true; stopped = false; progress = "Looking..."
        val app = c.applicationContext
        val main = Handler(Looper.getMainLooper())
        fun say(s: String) { progress = s; main.post(changed) }
        Thread {
            val wake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneguard:copymusic")
            @Suppress("DEPRECATION")
            val wifi = app.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "phoneguard:copymusic")
            var done = 0; var had = 0; var failed = 0; var full = false
            try {
                wake.acquire(60 * 60_000L); wifi.acquire()
                say("Looking...")
                val songs = ArrayList<Pair<DlnaItem, String>>() // the song and the playlist it came in
                gather(app, server, what, "", songs, HashSet(), 0)
                for ((n, pair) in songs.withIndex()) {
                    if (stopped) break
                    say("Copying ${n + 1} of ${songs.size}")
                    val (song, playlist) = pair
                    if (song.size > 0 && LocalMusic.freeBytes() - song.size < SPARE || LocalMusic.freeBytes() < SPARE) { full = true; break }
                    val (path, name) = Dlna.copyPath(song, playlist)
                    if (there(app, path, name, song.size)) had++ else if (fetch(app, song, path, name)) done++ else failed++
                }
            } catch (e: Exception) { Log.log(app, "home music: copy ${e.javaClass.simpleName}") } finally {
                try { if (wake.isHeld) wake.release() } catch (_: Exception) { }
                try { if (wifi.isHeld) wifi.release() } catch (_: Exception) { }
                copying = false
                val tally = listOfNotNull("Copied $done", had.takeIf { it > 0 }?.let { "$it already there" }, failed.takeIf { it > 0 }?.let { "$it failed" }).joinToString(", ")
                say((if (stopped) "Stopped. " else if (full) "Phone is full. " else "") + tally)
                Log.log(app, "home music: copied $done, had $had, failed $failed")
            }
        }.start()
    }

    /** The songs under [what], each once: folders can lead back to each other, so depth and repeats are limited. */
    private fun gather(c: Context, server: DlnaServer, what: DlnaItem, playlist: String, into: MutableList<Pair<DlnaItem, String>>, seen: HashSet<String>, depth: Int) {
        if (stopped || into.size >= MOST || depth > 4) return
        if (!what.folder) { if (seen.add(what.url)) into.add(what to playlist); return }
        if (!seen.add("folder:" + what.id)) return
        for (item in folder(c, server, what.id).orEmpty()) gather(c, server, item, if (what.playlist) what.title else playlist, into, seen, depth + 1)
    }

    private fun there(c: Context, path: String, name: String, size: Long): Boolean = try {
        c.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media.SIZE),
            MediaStore.Audio.Media.RELATIVE_PATH + "=? AND " + MediaStore.Audio.Media.DISPLAY_NAME + "=?", arrayOf(path, name), null)?.use { q ->
            var found = false
            while (q.moveToNext()) if (size <= 0 || q.getLong(0) == size) found = true
            found
        } ?: false
    } catch (_: Exception) { false }

    private fun fetch(c: Context, song: DlnaItem, path: String, name: String): Boolean {
        var uri: android.net.Uri? = null
        var conn: HttpURLConnection? = null
        return try {
            conn = open(song.url)
            if (conn.responseCode != 200) error("answer ${conn.responseCode}")
            uri = c.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name); put(MediaStore.Audio.Media.RELATIVE_PATH, path)
                put(MediaStore.Audio.Media.MIME_TYPE, song.mime.substringBefore(';')); put(MediaStore.Audio.Media.IS_PENDING, 1)
            }) ?: error("no file")
            var got = 0L
            c.contentResolver.openOutputStream(uri)!!.use { out ->
                conn.inputStream.use { input ->
                    val b = ByteArray(65536)
                    while (true) {
                        if (stopped) error("stopped")
                        val n = input.read(b); if (n < 0) break
                        out.write(b, 0, n); got += n
                        if (got > 1_000_000_000L) error("too big")
                    }
                }
            }
            val expected = conn.contentLengthLong
            if (got == 0L || (expected > 0 && got != expected)) error("cut short")
            c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            Log.log(c, "home music: a song did not copy (${e.message ?: e.javaClass.simpleName})")
            uri?.let { try { c.contentResolver.delete(it, null, null) } catch (_: Exception) { } } // nothing half-done is left
            false
        } finally { conn?.disconnect() }
    }
}
