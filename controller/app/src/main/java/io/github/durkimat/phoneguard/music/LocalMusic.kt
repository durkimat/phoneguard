package io.github.durkimat.phoneguard.music

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.core.MusicLibrary
import io.github.durkimat.phoneguard.core.Track

/**
 * The third music source: songs copied into the Music folder. This object is what the screens talk to and where they read the
 * state; the playing is in [LocalMusicService]. It reads Android's own index of files, which picks up what is copied over USB.
 */
object LocalMusic {
    data class State(
        val queue: List<Track> = emptyList(), val index: Int = 0, val playing: Boolean = false,
        val positionMs: Long = 0, val at: Long = 0, val durationMs: Long = 0,
        val shuffle: Boolean = false, val repeat: String = "off",
        /** "Album: ..." and the like: what was chosen to be played. */
        val from: String = "",
    )

    @Volatile var state = State()
        private set

    val track: Track? get() = state.queue.getOrNull(state.index)
    /** A song is chosen (playing or paused). */
    val active: Boolean get() = track != null
    val playing: Boolean get() = active && state.playing

    fun position(now: Long = System.currentTimeMillis()): Long = state.let { s ->
        val p = s.positionMs + if (s.playing) now - s.at else 0L
        if (s.durationMs > 0) p.coerceIn(0, s.durationMs) else p.coerceAtLeast(0)
    }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners.add(l) }
    fun offChange(l: () -> Unit) { listeners.remove(l) }
    internal fun set(s: State) { state = s; Handler(Looper.getMainLooper()).post { listeners.forEach { it() } } }

    fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    /** Every song under Music. Reads the index, so call off the main thread. */
    fun library(c: Context): MusicLibrary = try {
        val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE)
        val out = ArrayList<Track>()
        c.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, MediaStore.Audio.Media.RELATIVE_PATH + " LIKE ?", arrayOf(Environment.DIRECTORY_MUSIC + "/%"), null)?.use { q ->
            while (q.moveToNext()) out.add(MusicLibrary.track(q.getLong(0), q.getString(1).orEmpty(), q.getString(2).orEmpty(), q.getString(3), q.getString(4), q.getString(5), q.getInt(6), q.getLong(7), q.getLong(8)))
        }
        MusicLibrary(out)
    } catch (e: Exception) { Log.log(c, "music: cannot read the library ${e.javaClass.simpleName}"); MusicLibrary() }

    /** A queued song is coming from a server at home. */
    val streaming: Boolean get() = track?.url?.isNotEmpty() == true

    fun freeBytes(): Long = try { StatFs(Environment.getExternalStorageDirectory().path).availableBytes } catch (_: Exception) { -1L }

    /** Play [queue] from [start]. Other music is paused or let go first: only one thing plays. */
    fun play(c: Context, queue: List<Track>, start: Int, from: String, shuffle: Boolean = state.shuffle) {
        if (queue.isEmpty()) return
        val app = c.applicationContext
        Radio.release(app)
        Thread {
            try { if (Spotify.signedIn(app)) Spotify.pause(app) } catch (_: Exception) { }
            try { if (MusicController.info(app).playing) MusicController.pause(app) } catch (_: Exception) { }
        }.start()
        set(State(queue, start.coerceIn(0, queue.size - 1), playing = true, at = System.currentTimeMillis(), durationMs = queue[start.coerceIn(0, queue.size - 1)].durationMs, shuffle = shuffle, repeat = state.repeat, from = from))
        send(app, LocalMusicService.PLAY)
    }

    fun toggle(c: Context) { if (!active) return; if (playing) pause(c) else resume(c) }
    fun pause(c: Context) { if (playing) command { it.pause() } }
    fun resume(c: Context) {
        if (!active || playing) return
        Radio.stop(c)
        command { it.play() }
    }
    fun next() = command { it.step(1) }
    fun previous() = command { it.step(-1) }
    fun seek(ms: Long) = command { it.seek(ms) }
    fun toggleShuffle() = command { it.shuffle(!state.shuffle) }
    fun cycleRepeat() = command { it.repeat(when (state.repeat) { "off" -> "context"; "context" -> "track"; else -> "off" }) }
    fun duck(level: Float = 0.2f, ms: Long = 400) { LocalMusicService.instance?.rampTo(level, ms) }
    fun unduck(ms: Long = 800) { LocalMusicService.instance?.rampTo(1f, ms) }

    /** Stop and forget: the strip and Now playing drop it. */
    fun release(c: Context) {
        if (!active) return
        set(State(shuffle = state.shuffle, repeat = state.repeat))
        send(c.applicationContext, LocalMusicService.STOP)
    }

    /** A song's file has gone: take it out of what is queued. */
    fun removed(c: Context, id: Long) {
        val i = state.queue.indexOfFirst { it.id == id }
        if (i >= 0) { if (state.queue.size == 1) release(c) else command { it.remove(i) } }
    }

    private fun command(run: (LocalMusicService) -> Unit) { Handler(Looper.getMainLooper()).post { LocalMusicService.instance?.let(run) } }

    private fun send(c: Context, action: String) {
        val i = Intent(c, LocalMusicService::class.java).setAction(action)
        try { if (action == LocalMusicService.PLAY) c.startForegroundService(i) else c.startService(i) } catch (e: Exception) { Log.log(c, "music: could not start the player: ${e.javaClass.simpleName}") }
    }
}
