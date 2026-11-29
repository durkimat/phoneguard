package io.github.durkimat.phoneguard.music

import android.content.Context
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import io.github.durkimat.phoneguard.Log
import kotlin.math.max

/**
 * Levels for the Music screen's spectrum analyser. The radio is analysed inside its own player, from the decoded audio before it
 * reaches the volume control, so the bars do not depend on the phone's volume. Anything else (Spotify) is taken from the whole
 * output mix, which is after the volume, so there the bars follow it.
 * It only listens while the screen asks for it: each draw calls [use], and a second after the last draw it lets go.
 * Music playing on another device makes no sound here, so the bars simply fall.
 */
object Spectrum {
    const val BARS = 16
    /** Bar heights and held peaks, 0..1. Read by the drawing code. */
    val level = FloatArray(BARS)
    val peak = FloatArray(BARS)
    /** Debug builds only: made-up levels that stay put, because the emulator plays nothing. */
    private var demo = false
    fun showDemo() { if (!io.github.durkimat.phoneguard.BuildConfig.DEBUG) return; demo = true; for (i in 0 until BARS) { level[i] = .25f + .6f * Math.abs(Math.sin(i * .9)).toFloat(); peak[i] = (level[i] + .15f).coerceAtMost(1f) } }
    private val peakAge = LongArray(BARS)

    private val main = Handler(Looper.getMainLooper())
    /** The capture callbacks arrive on the thread that made the Visualizer, so it is made here and the FFT never runs on the screen's thread. */
    private val worker = android.os.HandlerThread("spectrum").also { it.start() }
    private val work = Handler(worker.looper)
    private var starting = false
    private var vis: Visualizer? = null
    private var lastUse = 0L
    private var failed = false
    /** The music volume's gain in dB (0 at full volume, negative below), refreshed while the screen draws: the mix is captured after it, so it is put back. */
    @Volatile private var volumeDb = 0.0
    private var volumeAt = 0L
    /** True while the radio player runs: its audio arrives through [feedPcm] and the output mix is not listened to. */
    @Volatile var radioPcm = false
    private val pcm = DoubleArray(1024)
    private var pcmFill = 0
    private var lastPcm = 0L
    private val watch = object : Runnable {
        override fun run() { if (System.currentTimeMillis() - lastUse > 1000) stop() else main.postDelayed(this, 500) }
    }

    fun use(c: Context) {
        if (demo) return
        val now = System.currentTimeMillis()
        lastUse = now; ctx = c.applicationContext
        if (now - volumeAt > 400) { volumeAt = now; volumeDb = streamGainDb(c) }
        if (radioPcm) {
            if (vis != null) stop()
            if (now - lastPcm > 400) for (i in 0 until BARS) { level[i] = max(0f, level[i] - 0.18f); peak[i] = max(level[i], peak[i] - 0.04f) } // paused or buffering: no audio is arriving, so the bars fall
            return
        }
        synchronized(this) { if (vis != null || failed || starting) return; starting = true }
        work.post { start(c.applicationContext) }
    }

    private fun start(c: Context) {
        try {
            val v = Visualizer(0)
            v.enabled = false
            // The mix is captured after the volume, and the 8-bit AS_PLAYED capture is nearly empty at a low volume. NORMALIZED scales each capture to full
            // range before it is cut to 8 bits, so the shape survives; the level is then restored from the 16-bit peak measurement and the volume's gain.
            try { v.scalingMode = Visualizer.SCALING_MODE_NORMALIZED } catch (_: Throwable) { }
            val measured = try { v.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) == Visualizer.SUCCESS } catch (_: Throwable) { false }
            v.captureSize = Visualizer.getCaptureSizeRange()[1] // the largest: 1024 gives about 21 Hz per bin
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vz: Visualizer?, wf: ByteArray?, rate: Int) {
                    if (wf == null) return
                    var gain = 1.0
                    if (measured && vz != null) {
                        val m = Visualizer.MeasurementPeakRms()
                        if (vz.getMeasurementPeakRms(m) == Visualizer.SUCCESS) gain = if (m.mPeak <= -9000) 0.0 else Math.pow(10.0, (m.mPeak / 100.0 - volumeDb) / 20.0).coerceAtMost(1.0)
                    }
                    feed(wf, rate, gain)
                }
                override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, rate: Int) {}
            }, Visualizer.getMaxCaptureRate(), true, false)
            v.enabled = true
            synchronized(this) { vis = v; starting = false }
            main.post { main.removeCallbacks(watch); main.postDelayed(watch, 500) }
            Log.log(c, "spectrum: listening")
        } catch (e: Throwable) { synchronized(this) { failed = true; starting = false }; Log.log(c, "spectrum: not available: ${e.javaClass.simpleName} ${e.message}") }
    }

    @Synchronized fun stop() {
        main.removeCallbacks(watch)
        try { vis?.enabled = false; vis?.release() } catch (_: Throwable) { }
        vis = null
        if (!demo) for (i in 0 until BARS) { level[i] = 0f; peak[i] = 0f }
    }

    // Fixed scale, so a quiet song looks quiet and a loud one fills the bars (following the loudest band made everything look like rock)
    private const val BOTTOM_DB = -52f
    private const val TOP_DB = -10f
    private var lastLog = 0L
    private var ctx: Context? = null
    /** The 8-bit waveform's own rounding noise is about -60 dB; anything under this is silence, whatever the lift would make of it. */
    private const val GATE_DB = -56f
    private const val LOW_HZ = 50.0
    private const val HIGH_HZ = 16000.0
    private val window = DoubleArray(1024) { 0.5 - 0.5 * Math.cos(2 * Math.PI * it / 1023) }

    /**
     * The phone's FFT output is only 8 bits and clips on strong bass, which made the low bars move whatever the music did, so the
     * FFT is done here from the raw waveform (unsigned 8-bit samples) with a Hann window. The 16 bars are spaced evenly by pitch
     * (50 Hz to 16 kHz); each is its RMS level in dB with a lift of about 1.5 dB per bar (music has far less energy up high),
     * scaled to the loudest recent band. Bars rise at once and fall steadily.
     */
    private fun feed(wave: ByteArray, rateMilliHz: Int, gain: Double) {
        if (wave.size != 1024) return
        analyse(DoubleArray(1024) { ((wave[it].toInt() and 0xFF) - 128) / 128.0 * gain }, rateMilliHz)
    }

    /** The music stream's volume as gain in dB for the output in use (0 for full volume); 0 if the phone will not say. */
    private fun streamGainDb(c: Context): Double = try {
        val am = c.getSystemService(android.media.AudioManager::class.java)
        val outs = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        val type = when {
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in outs -> android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES in outs -> android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET in outs -> android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
            else -> android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
        am.getStreamVolumeDb(android.media.AudioManager.STREAM_MUSIC, am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC), type).toDouble().coerceAtMost(0.0)
    } catch (_: Throwable) { 0.0 }

    /** The radio's decoded audio, as the player hands it on (16-bit PCM, any channels), mixed to mono and analysed 1024 samples at a time. */
    fun feedPcm(rateHz: Int, channels: Int, encoding: Int, buf: java.nio.ByteBuffer) {
        val now = System.currentTimeMillis()
        if (now - lastUse > 1500 || encoding != androidx.media3.common.C.ENCODING_PCM_16BIT || channels < 1) return // nobody is looking
        val b = buf.duplicate().order(java.nio.ByteOrder.nativeOrder())
        while (b.remaining() >= 2 * channels) {
            var s = 0.0
            for (ch in 0 until channels) s += b.short / 32768.0
            pcm[pcmFill++] = s / channels
            if (pcmFill == pcm.size) { pcmFill = 0; lastPcm = now; analyse(pcm, rateHz * 1000) }
        }
    }

    private fun analyse(x: DoubleArray, rateMilliHz: Int) {
        val n = x.size
        // take the average out first: a constant offset leaks into the lowest bands and kept the two bottom bars lit
        var mean = 0.0
        for (i in 0 until n) mean += x[i]
        mean /= n
        val re = DoubleArray(n) { (x[it] - mean) * window[it] }
        val im = DoubleArray(n)
        fft(re, im)
        val bins = n / 2
        val hzPerBin = (if (rateMilliHz < 8_000_000) 44_100_000 else rateMilliHz) / 1000.0 / n // some builds pass the capture rate here
        val now = System.currentTimeMillis()
        val db = FloatArray(BARS)
        for (b in 0 until BARS) {
            val loHz = LOW_HZ * Math.pow(HIGH_HZ / LOW_HZ, b / BARS.toDouble())
            val hiHz = LOW_HZ * Math.pow(HIGH_HZ / LOW_HZ, (b + 1) / BARS.toDouble())
            var from = (loHz / hzPerBin).toInt().coerceIn(1, bins - 1)
            var to = (hiHz / hzPerBin).toInt().coerceIn(from, bins - 1)
            if (to == from) { from = ((loHz + hiHz) / 2 / hzPerBin).toInt().coerceIn(1, bins - 1); to = from } // narrower than a bin: the one at its centre
            // the strongest bin, not the average: a voice or an instrument is a few sharp lines, and averaging them with the
            // empty bins around them flattened the middle bars into the same muddle
            var top = 0.0
            for (k in from..to) top = max(top, re[k] * re[k] + im[k] * im[k])
            val amp = Math.sqrt(top) / (n / 4.0) // 1.0 is a full-scale sine
            val raw = (20 * Math.log10(amp + 1e-6)).toFloat()
            db[b] = if (raw < GATE_DB) -200f else raw + b * 1.0f
        }
        val loud = db.max().coerceAtLeast(-100f)
        if (now - lastLog > 5000) { lastLog = now; ctx?.let { Log.log(it, "spectrum: volume ${"%.0f".format(volumeDb)} dB, loudest band ${"%.0f".format(loud)} dB bands " + db.joinToString(" ") { "%.0f".format(it) }) } }
        for (b in 0 until BARS) {
            val v = Math.pow(((db[b] - BOTTOM_DB) / (TOP_DB - BOTTOM_DB)).coerceIn(0f, 1f).toDouble(), 1.4).toFloat() // a curve, so middling levels sit low and real peaks stand out
            level[b] = if (v > level[b]) v else max(v, level[b] - 0.18f)
            if (level[b] >= peak[b]) { peak[b] = level[b]; peakAge[b] = now }
            else if (now - peakAge[b] > 450) peak[b] = max(level[b], peak[b] - 0.04f)
        }
    }

    /** In-place radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * Math.PI / len
            val wr = Math.cos(ang); val wi = Math.sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
