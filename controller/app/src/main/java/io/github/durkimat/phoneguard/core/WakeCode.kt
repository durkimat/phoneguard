package io.github.durkimat.phoneguard.core

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The wake text: "pg-wake NNNNNNNN" (companion/worker/src/hub/wake.js makes it, with the same test values). The eight digits come from
 * HMAC-SHA256 over a counter with a key only this phone and its companion hold. The text means only "check in now"; what to do comes from
 * the companion afterwards, so a forged text can do no more than make the phone sync.
 */
object WakeCode {
    /** How far ahead of the last code taken a counter may be, so texts that never arrived do not lock the phone out. */
    const val WINDOW = 20
    private val SHAPE = Regex("pg-wake (\\d{8})")

    /** The eight digits of a text that is exactly a wake text, or null: anything else around them makes it an ordinary text. */
    fun digitsIn(text: String): String? = SHAPE.matchEntire(text)?.groupValues?.get(1)

    fun digits(keyHex: String, counter: Long): String {
        val key = ByteArray(keyHex.length / 2) { keyHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal("wake|$counter".toByteArray())
        val n = ((mac[0].toLong() and 0xff) shl 24) or ((mac[1].toLong() and 0xff) shl 16) or ((mac[2].toLong() and 0xff) shl 8) or (mac[3].toLong() and 0xff)
        return (n % 100_000_000L).toString().padStart(8, '0')
    }

    /** The counter this text is for (the first after [last], up to [WINDOW] ahead), or 0. */
    fun match(keyHex: String, last: Long, text: String): Long {
        if (keyHex.length != 64 || !keyHex.all { it in '0'..'9' || it in 'a'..'f' }) return 0
        val d = digitsIn(text) ?: return 0
        for (c in last + 1..last + WINDOW) if (digits(keyHex, c) == d) return c
        return 0
    }
}
