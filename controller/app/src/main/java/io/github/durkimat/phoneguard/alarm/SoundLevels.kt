package io.github.durkimat.phoneguard.alarm

import android.content.Context
import android.media.AudioManager
import io.github.durkimat.phoneguard.core.RingLadder

/**
 * Our own Ringtone and Messages levels. Android ties the ring and notification streams together (one index for both), and its lowest steps
 * are loud, so the two levels are kept here instead: eleven positions drawn as seven bars (the quietest bars have hidden sub-steps), each with
 * a gain applied to the saved tune files and to the tones we play ourselves. The system streams are held at full so the gain alone sets the
 * loudness, and a zero on one never touches the other.
 */
object SoundLevels {
    const val RING = "ring"; const val MSG = "sms"
    const val MAX = 10; const val DEFAULT = 8
    /** Gain at each position (a roughly perceptual curve: bar 1 is about 30 dB below full). */
    private val GAIN = doubleArrayOf(0.0, 0.02, 0.04, 0.07, 0.11, 0.16, 0.23, 0.34, 0.5, 0.7, 1.0)

    private fun sp(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("tones", Context.MODE_PRIVATE)
    fun pos(c: Context, slot: String): Int = sp(c).getInt("vol_$slot", DEFAULT).coerceIn(0, MAX)
    fun setPos(c: Context, slot: String, p: Int) { sp(c).edit().putInt("vol_$slot", p.coerceIn(0, MAX)).apply(); if (slot == RING) ringLive = p.coerceIn(0, MAX) }
    /** The ringer step as last set, kept in memory so a ringing call can follow the keys live (-1 until first set). */
    @Volatile var ringLive = -1
    fun gain(c: Context, slot: String): Double = GAIN[pos(c, slot)]
    fun gainAt(p: Int): Double = GAIN[p.coerceIn(0, MAX)]

    /**
     * The ringer choice, ours alone (the phone's own "vibrate when ringing" is never read): 0 ring, 2 vibrate, 3 silent ([RingLadder]).
     * The phone's ringer mode follows it, and when something else moved the ringer mode (a school mode, say) that wins.
     */
    fun choice(c: Context): Int = prefs(c).getInt("ringer", -1)
    fun setChoice(c: Context, i: Int) { prefs(c).edit().putInt("ringer", i.coerceIn(0, 3)).apply() }
    fun effective(c: Context): Int {
        prefs(c) // an old "ring only" is turned into the two ticks before anything reads them
        val mode = try { c.getSystemService(AudioManager::class.java).ringerMode } catch (_: Exception) { AudioManager.RINGER_MODE_NORMAL }
        return when (mode) { AudioManager.RINGER_MODE_VIBRATE -> RingLadder.VIBRATE; AudioManager.RINGER_MODE_SILENT -> RingLadder.SILENT; else -> RingLadder.RING }
    }
    fun sounds(c: Context) = effective(c) == RingLadder.RING
    /** Whether the phone buzzes for this kind (RING calls, MSG texts and WhatsApp): its own Vibrate tick, with Ring or Vibrate. In Silent nothing buzzes. */
    fun buzzes(c: Context, slot: String = RING) = effective(c) != RingLadder.SILENT && vibrates(c, slot)

    /** The settings, with the retired "ring only" choice (1) moved to what it meant: Ring, with neither kind vibrating. */
    private fun prefs(c: Context): android.content.SharedPreferences = sp(c).also {
        if (it.getInt("ringer", -1) == 1) it.edit().putInt("ringer", RingLadder.RING).putBoolean("vib_$RING", false).putBoolean("vib_$MSG", false).apply()
    }
    /** The Vibrate setting of Sound > Calls (RING) and Sound > Messages (MSG): on unless switched off. */
    fun vibrates(c: Context, slot: String): Boolean = prefs(c).getBoolean("vib_$slot", true)
    fun setVibrates(c: Context, slot: String, on: Boolean) { prefs(c).edit().putBoolean("vib_$slot", on).apply() }

    /** Holds the ring and notification streams at full while the ringer is normal, so only our gain sets the loudness. */
    fun pin(c: Context) {
        try {
            val am = c.getSystemService(AudioManager::class.java)
            if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
            for (s in intArrayOf(AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION)) {
                val m = am.getStreamMaxVolume(s)
                if (am.getStreamVolume(s) != m) am.setStreamVolume(s, m, 0)
            }
        } catch (_: Exception) { }
    }
}
