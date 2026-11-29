package io.github.durkimat.phoneguard.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import io.github.durkimat.phoneguard.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

/** What a picture is, which says how it may be drawn: a Spotify cover is never recoloured, dithered or covered. */
enum class ArtKind { SPOTIFY, COVER, LOGO }

class Art(val bitmap: Bitmap, val kind: ArtKind)

/**
 * Fetches and keeps the pictures for Now playing ([ArtRules] says which). Pictures are only looked for while Now playing is on
 * screen. Answers, including "there is none", are kept on the phone, so a song is looked up once. A server that is busy or out of
 * reach is not an answer: it is asked again a little later. The lookups send the artist and song, or the station's address.
 */
object ArtLoader {
    private const val MOST_FILES = 150
    private const val MOST_BYTES = 1_500_000
    private const val NONE_FOR_MS = 7L * 24 * 3_600_000
    private const val RETRY_AFTER_MS = 60_000L
    /** MusicBrainz asks for no more than one request a second. */
    private const val SPACING_MS = 1_200L

    private val memory = object : LruCache<String, Art>(12) {}
    private val nothing = HashMap<String, Long>() // key to when it may be tried again
    private val busy = HashSet<String>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "artwork").apply { priority = Thread.MIN_PRIORITY } }
    private val ui by lazy { Handler(Looper.getMainLooper()) }
    private var lastSearch = 0L

    private class Unreachable(message: String) : IOException(message)

    /** The picture for [m] if it is at hand; if it is not yet, it is fetched and [onReady] is told when there is one to show. */
    fun want(c: Context, m: MusicInfo, onReady: () -> Unit): Art? {
        if (!m.active) return null
        val app = c.applicationContext
        if (m.source != "radio") { // Spotify: its own picture, from its account service or from the app playing on this phone
            m.art?.let { return Art(it, ArtKind.SPOTIFY) }
            return if (m.artUrl.isEmpty()) null else cached("u:" + m.artUrl, onReady) { picture(app, m.artUrl)?.let { Art(it, ArtKind.SPOTIFY) } }
        }
        val song = if (m.buffering) null else ArtRules.radioSong(m.title, m.artist, m.station)
        val cover = if (song == null) null else cached("s:" + song.artist.lowercase() + "\n" + song.title.lowercase(), onReady) { cover(app, song)?.let { Art(it, ArtKind.COVER) } }
        if (cover != null) return cover
        if (m.streamUrl.isEmpty()) return null
        return cached("l:" + m.streamUrl, onReady) { logo(app, m.streamUrl, m.station)?.let { Art(it, ArtKind.LOGO) } }
    }

    @Synchronized private fun cached(key: String, onReady: () -> Unit, fetch: () -> Art?): Art? {
        memory.get(key)?.let { return it }
        if ((nothing[key] ?: 0L) > System.currentTimeMillis() || !busy.add(key)) return null
        worker.execute {
            var art: Art? = null
            var again = NONE_FOR_MS
            try { art = fetch() } catch (e: Unreachable) { again = RETRY_AFTER_MS } catch (e: Throwable) { again = RETRY_AFTER_MS }
            synchronized(this) {
                busy.remove(key)
                val a = art
                if (a != null) memory.put(key, a) else nothing[key] = System.currentTimeMillis() + again
            }
            if (art != null) ui.post(onReady)
        }
        return null
    }

    private fun folder(c: Context) = File(c.cacheDir, "artwork").apply { mkdirs() }
    private fun file(c: Context, key: String) = File(folder(c), MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    private fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth < 48 || size.outHeight < 48) return null // too small to be worth showing
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / sample > 600) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** The bytes at [url], or null when there is nothing there; [Unreachable] when it is worth asking again. https only. */
    private fun get(url: String): ByteArray? {
        if (!url.startsWith("https://")) return null
        val h = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { return null }
        try {
            h.connectTimeout = 6000; h.readTimeout = 8000; h.setRequestProperty("User-Agent", ArtRules.agentFor(url)); h.instanceFollowRedirects = !url.startsWith("https://musicbrainz.org/") // the contact goes to MusicBrainz and nowhere it might send us on
            val code = h.responseCode
            if (code == 429 || code >= 500) throw Unreachable("busy $code")
            if (code != 200) return null
            val out = java.io.ByteArrayOutputStream()
            h.inputStream.use { input ->
                val buf = ByteArray(16_384)
                while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > MOST_BYTES) return null }
            }
            return out.toByteArray()
        } catch (e: Unreachable) { throw e } catch (e: IOException) { throw Unreachable(e.javaClass.simpleName) } finally { h.disconnect() }
    }

    private fun picture(c: Context, url: String): Bitmap? {
        val f = file(c, url)
        if (f.length() > 0) decode(f.readBytes())?.let { f.setLastModified(System.currentTimeMillis()); return it }
        val bytes = get(url) ?: return null
        val b = decode(bytes) ?: return null
        f.writeBytes(bytes); trim(c)
        return b
    }

    /** What a lookup found, remembered as the picture's address (empty: there is none, believed for a week). */
    private fun remembered(c: Context, key: String, find: () -> String): String {
        val f = file(c, "a:$key")
        if (f.exists()) { val was = f.readText(); if (was.isNotEmpty() || System.currentTimeMillis() - f.lastModified() < NONE_FOR_MS) return was }
        val found = find()
        f.writeText(found); trim(c)
        return found
    }

    private fun cover(c: Context, song: ArtRules.Song): Bitmap? {
        val address = remembered(c, "song:" + song.artist.lowercase() + "\n" + song.title.lowercase()) {
            val wait = lastSearch + SPACING_MS - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastSearch = System.currentTimeMillis()
            val answer = get(ArtRules.searchUrl(song)) ?: return@remembered ""
            ArtRules.records(String(answer)).firstNotNullOfOrNull { record -> ArtRules.coverUrl(record).takeIf { picture(c, it) != null } }.orEmpty()
        }
        return if (address.isEmpty()) null else picture(c, address)
    }

    private fun logo(c: Context, stream: String, name: String): Bitmap? {
        val address = remembered(c, "logo:$stream") {
            fun ask(path: String) = get("https://all.api.radio-browser.info/json/$path")?.let { ArtRules.logo(String(it)) }.orEmpty()
            ask("stations/byurl?url=" + URLEncoder.encode(stream, "UTF-8")).ifEmpty {
                if (name.isBlank()) "" else ask("stations/search?nameExact=true&order=clickcount&reverse=true&limit=5&name=" + URLEncoder.encode(name, "UTF-8"))
            }
        }
        return if (address.isEmpty()) null else try { picture(c, address) } catch (e: Unreachable) { null }
    }

    /** Keeps the store small: the pictures used longest ago go first. */
    private fun trim(c: Context) {
        val all = folder(c).listFiles() ?: return
        if (all.size > MOST_FILES) all.sortedBy { it.lastModified() }.take(all.size - MOST_FILES).forEach { if (!it.delete()) Log.log(c, "artwork: could not tidy a file") }
    }
}
