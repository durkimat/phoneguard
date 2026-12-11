package io.github.durkimat.phoneguard.core

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The unlock code typed on the phone as `*#NNNNNN` (companion/worker/src/hub/unlock.js makes it, with the same test values). The six digits
 * come from HMAC-SHA256 over the 5-minute window, the mode and the length, with a key only this phone and its companion hold, so no data is
 * needed and a code for one mode or length cannot be used for another.
 */
object UnlockCode {
    const val WINDOW_MS = 300_000L
    val MINUTES = listOf(30, 60, 120, 240)
    private val DIALED = Regex("\\*#(\\d{6})#?")

    /** The six digits in something typed in the dialler (`*#123456`, with an optional closing `#`), or null. */
    fun digitsIn(dialed: String): String? = DIALED.matchEntire(dialed)?.groupValues?.get(1)

    fun digits(keyHex: String, window: Long, mode: String, minutes: Int): String {
        val key = ByteArray(keyHex.length / 2) { keyHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal("unlock|$window|$mode|$minutes".toByteArray())
        val n = ((mac[0].toLong() and 0xff) shl 24) or ((mac[1].toLong() and 0xff) shl 16) or ((mac[2].toLong() and 0xff) shl 8) or (mac[3].toLong() and 0xff)
        return (n % 1_000_000L).toString().padStart(6, '0')
    }

    class Hit(val mode: String, val minutes: Int, val window: Long)

    /** Which mode and length these digits are for: this window, the one before (a code made just before the change) and the next (a clock a little fast). */
    fun match(keyHex: String, modes: List<String>, nowMs: Long, entered: String): Hit? {
        if (keyHex.length != 64 || !keyHex.all { it in '0'..'9' || it in 'a'..'f' } || !entered.matches(Regex("\\d{6}"))) return null
        val w = nowMs / WINDOW_MS
        for (win in w - 1..w + 1) for (mode in modes) for (m in MINUTES) if (digits(keyHex, win, mode, m) == entered) return Hit(mode, m, win)
        return null
    }

    /** How long entry stays locked after [fails] wrong codes in a row: nothing for 4, then 15 minutes at 5 and every 5 more, doubling (at most a day). */
    fun lockMinutes(fails: Int): Int = if (fails < 5 || fails % 5 != 0) 0 else minOf(15 shl minOf((fails / 5) - 1, 7), 1440)
}
