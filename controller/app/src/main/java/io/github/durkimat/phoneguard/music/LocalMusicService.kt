package io.github.durkimat.phoneguard.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.launcher.LauncherActivity

/** Plays the queued files with ExoPlayer (one song runs into the next), with a media session for headset buttons. */
class LocalMusicService : Service() {
    companion object {
        const val PLAY = "local.play"; const val STOP = "local.stop"; private const val CHANNEL = "local_music"; private const val ID = 72
        @Volatile var instance: LocalMusicService? = null
    }

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private val main = Handler(Looper.getMainLooper())
    private var ramp: Runnable? = null
    private var failures = 0

    override fun onCreate() { super.onCreate(); instance = this }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onDestroy() { release(); if (instance === this) instance = null; super.onDestroy() }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == PLAY && LocalMusic.active) {
            startForeground(ID, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            begin()
        } else { release(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_NOT_STICKY
    }

    private fun begin() {
        val s = LocalMusic.state
        val p = player ?: create()
        failures = 0
        p.volume = 1f
        p.shuffleModeEnabled = s.shuffle
        p.repeatMode = mode(s.repeat)
        p.setMediaItems(s.queue.map { MediaItem.Builder().setMediaId(it.id.toString()).setUri(if (it.url.isEmpty()) LocalMusic.uri(it.id) else android.net.Uri.parse(it.url)).build() }, s.index, 0L)
        p.setWakeMode(if (s.queue.any { it.url.isNotEmpty() }) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL) // a stream needs Wi-Fi kept up too
        p.prepare()
        p.playWhenReady = true
        Spectrum.radioPcm = true
    }

    private fun create(): ExoPlayer {
        // the spectrum analyser listens here, as for the radio
        val tee = TeeAudioProcessor(object : TeeAudioProcessor.AudioBufferSink {
            private var rate = 44100; private var channels = 2; private var encoding = C.ENCODING_PCM_16BIT
            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) { rate = sampleRateHz; channels = channelCount; this.encoding = encoding }
            override fun handleBuffer(buffer: java.nio.ByteBuffer) { Spectrum.feedPcm(rate, channels, encoding, buffer) }
        })
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).setAudioProcessors(arrayOf(tee)).build()
        }
        val p = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { sync(p) }
            override fun onPlayerError(e: PlaybackException) {
                Log.log(this@LocalMusicService, "music: cannot play a file ${e.errorCodeName}")
                // skip a file that will not play, but do not go round for ever when none will
                if (++failures <= p.mediaItemCount && p.hasNextMediaItem()) { p.seekToNextMediaItem(); p.prepare() } else LocalMusic.release(this@LocalMusicService)
            }
        })
        player = p
        session = MediaSession(this, "PhoneGuardMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { LocalMusic.resume(this@LocalMusicService) }
                override fun onPause() { LocalMusic.pause(this@LocalMusicService) }
                override fun onStop() { LocalMusic.release(this@LocalMusicService) }
                override fun onSkipToNext() { step(1) }
                override fun onSkipToPrevious() { step(-1) }
                override fun onSeekTo(pos: Long) { seek(pos) }
            })
            isActive = true
        }
        return p
    }

    fun play() { player?.let { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0, 0); it.volume = 1f; it.play() } }
    fun pause() { player?.pause() }
    /** Previous goes back to the start of the song first, as music players do. */
    fun step(by: Int) { player?.let { if (by > 0) it.seekToNext() else it.seekToPrevious(); it.play() } }
    fun seek(ms: Long) { player?.seekTo(ms) }
    fun shuffle(on: Boolean) { player?.shuffleModeEnabled = on }
    fun repeat(to: String) { player?.repeatMode = mode(to) }
    fun remove(index: Int) {
        val p = player ?: return
        val queue = LocalMusic.state.queue.toMutableList()
        if (index !in queue.indices) return
        queue.removeAt(index)
        LocalMusic.set(LocalMusic.state.copy(queue = queue, index = p.currentMediaItemIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))))
        p.removeMediaItem(index)
    }

    private fun mode(repeat: String) = when (repeat) { "context" -> Player.REPEAT_MODE_ALL; "track" -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }

    /** Moves the player's volume to [target] over [ms] in small steps. */
    fun rampTo(target: Float, ms: Long) {
        main.post {
            ramp?.let { main.removeCallbacks(it) }
            val p = player ?: return@post
            val from = p.volume; val steps = (ms / 30).toInt().coerceAtLeast(1); var n = 0
            val r = object : Runnable { override fun run() {
                n++
                try { p.volume = (from + (target - from) * n / steps).coerceIn(0f, 1f) } catch (_: Exception) { }
                if (n < steps) main.postDelayed(this, 30) else ramp = null
            } }
            ramp = r; main.post(r)
        }
    }

    private fun sync(p: ExoPlayer) {
        if (player !== p || !LocalMusic.active) return
        if (p.isPlaying) failures = 0
        val playing = p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE
        val index = p.currentMediaItemIndex.coerceIn(0, (LocalMusic.state.queue.size - 1).coerceAtLeast(0))
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: LocalMusic.state.queue.getOrNull(index)?.durationMs ?: 0L
        LocalMusic.set(LocalMusic.state.copy(index = index, playing = playing, positionMs = p.currentPosition.coerceAtLeast(0), at = System.currentTimeMillis(), durationMs = duration,
            shuffle = p.shuffleModeEnabled, repeat = when (p.repeatMode) { Player.REPEAT_MODE_ALL -> "context"; Player.REPEAT_MODE_ONE -> "track"; else -> "off" }))
        updateSession()
    }

    private fun updateSession() {
        val s = session ?: return
        val t = LocalMusic.track ?: return
        val st = LocalMusic.state
        s.setMetadata(android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, t.title).putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, t.artist)
            .putString(android.media.MediaMetadata.METADATA_KEY_ALBUM, t.album).putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, st.durationMs).build())
        s.setPlaybackState(PlaybackState.Builder().setState(if (st.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, st.positionMs, if (st.playing) 1f else 0f)
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO).build())
    }

    private fun release() {
        ramp?.let { main.removeCallbacks(it) }; ramp = null
        if (player != null) Spectrum.radioPcm = false
        player?.release(); player = null
        session?.release(); session = null
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "My music", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("My music").setOngoing(true).setContentIntent(open).build()
    }
}
