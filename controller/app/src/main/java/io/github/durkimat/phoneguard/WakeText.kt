package io.github.durkimat.phoneguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import io.github.durkimat.phoneguard.core.WakeCode

/**
 * Waking the phone by text (docs/wake-by-text.md). A text that is exactly "pg-wake" and eight digits that verify against this phone's key
 * is taken once: the phone turns data on and checks in with the companion, which then hands over whatever is waiting (Track now, a ring).
 * Such a text is hidden in Phone Guard's own text list and its notification is cleared; any other text, even one that looks similar, is shown as normal.
 * The phone's own Messages app still stores it: only the default texting app may delete a text.
 */
object WakeText {
    private fun sp(c: Context) = c.getSharedPreferences("wake", Context.MODE_PRIVATE)
    private const val SEEN = 40

    /** Whether this phone can receive and tell the companion so (state.wake): the permission to see incoming texts. */
    fun ready(c: Context): Boolean = c.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    private fun key(c: Context): String = Store.config(c)?.wakeKey.orEmpty()

    /** A new key (the parent switched it on again after a reset) starts the count again. */
    @Synchronized private fun syncKey(c: Context, key: String) {
        if (sp(c).getString("key", "") != key) sp(c).edit().putString("key", key).putLong("last", 0).putString("seen", "").apply()
    }

    private fun seen(c: Context): List<String> = sp(c).getString("seen", "").orEmpty().split(",").filter { it.isNotEmpty() }

    /** A text that is a genuine wake text: taken once, and its digits remembered so it can be hidden afterwards. */
    @Synchronized fun take(c: Context, text: String, now: Long = System.currentTimeMillis()): Boolean {
        val key = key(c); if (key.isEmpty()) return false
        syncKey(c, key)
        val n = WakeCode.match(key, sp(c).getLong("last", 0), text); if (n == 0L) return false
        val d = WakeCode.digitsIn(text) ?: return false
        sp(c).edit().putLong("last", n).putString("seen", (listOf(d) + seen(c)).take(SEEN).joinToString(",")).putLong("at", now).apply()
        return true
    }

    /** Whether to hide this text: it has the whole shape and its digits are one this phone took (or would take: the notification can come first). */
    fun isWake(c: Context, text: String): Boolean {
        val d = WakeCode.digitsIn(text) ?: return false
        if (d in seen(c)) return true
        val key = key(c); if (key.isEmpty()) return false
        syncKey(c, key)
        return WakeCode.match(key, sp(c).getLong("last", 0), text) != 0L
    }

    fun lastAt(c: Context): Long = sp(c).getLong("at", 0)
}

class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val body = try { Telephony.Sms.Intents.getMessagesFromIntent(i).joinToString("") { it.messageBody.orEmpty() } } catch (_: Exception) { return }
        if (!WakeText.take(c, body)) return
        Log.log(c, "wake text taken")
        io.github.durkimat.phoneguard.notes.NoteService.instance?.clearMessaging()
        io.github.durkimat.phoneguard.companion.WorkerLink.runAsync(c, "wake", goAsync())
    }
}
