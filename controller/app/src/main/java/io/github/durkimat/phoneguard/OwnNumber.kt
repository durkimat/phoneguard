package io.github.durkimat.phoneguard

import android.content.Context
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

/** This phone's own number, when the SIM or the network tells it (many do not): reported to the companion so a wake text can be addressed without typing the number. */
object OwnNumber {
    fun read(c: Context): String {
        try {
            val sm = c.getSystemService(SubscriptionManager::class.java)
            for (s in sm.activeSubscriptionInfoList.orEmpty()) {
                val n = try { sm.getPhoneNumber(s.subscriptionId) } catch (_: Exception) { "" }
                if (digits(n).length >= 8) return digits(n)
            }
        } catch (_: Exception) { }
        try {
            @Suppress("DEPRECATION") val n = c.getSystemService(TelephonyManager::class.java).line1Number.orEmpty()
            if (digits(n).length >= 8) return digits(n)
        } catch (_: Exception) { }
        return ""
    }

    /** Digits with a leading + kept as a leading 00 marker removed: "+44 7700 900701" and "07700 900701" stay recognisable for the companion. */
    private fun digits(s: String): String = (if (s.trim().startsWith("+")) "+" else "") + s.filter { it.isDigit() }
}
