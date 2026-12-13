package io.github.durkimat.phoneguard.backup

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.UserManager
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.Telephony
import io.github.durkimat.phoneguard.Clock
import io.github.durkimat.phoneguard.ContactStore
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.WakeText
import io.github.durkimat.phoneguard.alarm.AlarmMath
import io.github.durkimat.phoneguard.alarm.AlarmStore
import io.github.durkimat.phoneguard.alarm.ClockPrefs
import io.github.durkimat.phoneguard.calendar.AndroidCalendar
import io.github.durkimat.phoneguard.calendar.CalEvent
import io.github.durkimat.phoneguard.companion.EncKey
import io.github.durkimat.phoneguard.companion.SealedSecret
import io.github.durkimat.phoneguard.companion.WorkerLink
import io.github.durkimat.phoneguard.core.BackupCrypto
import io.github.durkimat.phoneguard.core.BackupData
import io.github.durkimat.phoneguard.launcher.LauncherData
import io.github.durkimat.phoneguard.whatsapp.LearnedStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Contacts, texts, call log and the child's own choices, saved once a day to the parent's companion, encrypted before they leave the phone,
 * and put back when the parent asks. The parent can restore a backup but the companion and its page cannot read one.
 */
object Backup {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_TEXTS = 20_000
    private const val MAX_CALLS = 2_000

    /** Set by the launcher while it is in front, so what was put back shows at once. */
    @Volatile var onRestored: (() -> Unit)? = null

    private fun sp(c: Context) = c.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("backup", Context.MODE_PRIVATE)

    /** The parent's settings from the config: the key to encrypt to, "back up now", and a restore to do. */
    fun configure(c: Context, profile: JSONObject) {
        val b = profile.optJSONObject("backup")
        sp(c).edit().putString("key", b?.optString("key").orEmpty()).putLong("asked", b?.optLong("now") ?: 0L)
            .putString("restore", profile.optJSONObject("restore")?.toString().orEmpty()).apply()
    }

    fun forget(c: Context) { sp(c).edit().clear().apply() }

    /** For the check-in report. */
    fun report(c: Context): JSONObject? {
        val s = sp(c)
        val done = s.getString("restored", "").orEmpty()
        if (s.getString("key", "").isNullOrEmpty() && done.isEmpty()) return null
        return JSONObject().put("last", s.getLong("last", 0)).also { o ->
            s.getString("error", "")?.takeIf { it.isNotEmpty() }?.let { o.put("error", it) }
            if (done.isNotEmpty()) o.put("restore", JSONObject(done))
        }
    }

    /** After a check-in: put a backup back if the parent asked, then make one if one is due. True when the parent's page should hear about it. */
    @Synchronized fun step(c: Context): Boolean {
        if (c.getSystemService(UserManager::class.java)?.isUserUnlocked == false) return false   // contacts and texts are locked until the first unlock
        val restored = try { restoreIfAsked(c) } catch (e: Exception) { Log.log(c, "restore: ${e.javaClass.simpleName} ${e.message?.take(80)}"); false }
        val made = try { backUpIfDue(c) } catch (e: Exception) {
            Log.log(c, "backup: ${e.javaClass.simpleName} ${e.message?.take(80)}")
            sp(c).edit().putString("error", "${e.javaClass.simpleName}: ${e.message?.take(60)}").apply(); false
        }
        return restored || made
    }

    private fun unmetered(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    private fun backUpIfDue(c: Context): Boolean {
        val s = sp(c)
        val key = s.getString("key", "").orEmpty(); if (key.isEmpty()) return false
        val now = Clock.now(); val asked = s.getLong("asked", 0); val done = s.getLong("done", 0)
        if (!BackupData.due(now, s.getLong("last", 0), s.getLong("lastTry", 0), asked, done, unmetered(c))) return false
        s.edit().putLong("lastTry", now).apply()
        val data = collect(c)
        // the same as last week's is not sent again (unless the parent asked, or the key is new)
        val hash = MessageDigest.getInstance("SHA-256").digest((key + data.toString()).toByteArray()).joinToString("") { "%02x".format(it) }
        if (asked <= done && hash == s.getString("hash", "") && now - s.getLong("sent", 0) < 7 * 86_400_000L) { s.edit().putLong("last", now).apply(); return false }
        val did = WorkerLink.deviceId(c)
        var (head, bytes) = BackupCrypto.encrypt(key, did, data.toString().toByteArray())
        while (bytes.size > MAX_BYTES && (data.optJSONArray("texts")?.length() ?: 0) > 100) {   // the oldest texts go first
            val t = data.getJSONArray("texts"); data.put("texts", JSONArray(BackupData.objects(t).takeLast(t.length() / 2)))
            val again = BackupCrypto.encrypt(key, did, data.toString().toByteArray()); head = again.first; bytes = again.second
        }
        val info = JSONObject()
        for (k in listOf("contacts", "texts", "calls", "events")) info.put(k, data.optJSONArray(k)?.length() ?: 0)
        info.put("alarms", data.optJSONObject("alarms")?.optInt("count") ?: 0)
        val (code, text) = WorkerLink.backupPost(c, head.toString(), info.toString(), bytes)
        if (code != 200) { s.edit().putString("error", "HTTP $code ${text.take(60)}").apply(); Log.log(c, "backup: HTTP $code"); return false }
        s.edit().putLong("last", now).putLong("sent", now).putLong("done", asked).putString("hash", hash).remove("error").apply()
        Log.log(c, "backup: sent ${bytes.size} bytes, $info")
        return true
    }

    private fun restoreIfAsked(c: Context): Boolean {
        val s = sp(c)
        val ask = s.getString("restore", "").orEmpty().takeIf { it.isNotEmpty() }?.let { JSONObject(it) } ?: return false
        val n = ask.getString("n"); if (s.getString("restoredN", "") == n) return false
        fun finish(result: JSONObject): Boolean { s.edit().putString("restoredN", n).putString("restored", result.put("n", n).toString()).apply(); return true }
        fun failed(why: String): Boolean { Log.log(c, "restore: $why"); return finish(JSONObject().put("ok", false).put("error", why)) }
        val mine = EncKey.privateKey() ?: return failed("this phone cannot open the key")
        val priv = SealedSecret.open(mine, WorkerLink.deviceId(c), "backup.key", ask.getJSONObject("key")) ?: return failed("the key could not be opened")
        val got = WorkerLink.backupGet(c, ask.getString("id"))   // a network error throws: tried again at the next check-in
        if (got.code == 403 || got.code == 404) return failed("the backup is not there")
        if (got.code != 200) return false
        val data = try { JSONObject(String(BackupCrypto.decrypt(BackupCrypto.privateKey(priv), JSONObject(got.head), got.did, got.bytes))) }
            catch (e: Exception) { return failed("the backup could not be opened") }
        val counts = apply(c, data)
        Log.log(c, "restore: added $counts")
        onRestored?.invoke()
        return finish(counts.put("ok", true))
    }

    // ---- what goes in --------------------------------------------------------------------------------------------

    private fun launcher(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private fun kept(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("kept", Context.MODE_PRIVATE)
    private fun radio(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("radio", Context.MODE_PRIVATE)
    private fun restoredTextsFile(c: Context) = File(c.filesDir, "restored-texts.json")
    private fun wordsFile(c: Context) = File(c.applicationContext.filesDir, "learned-words.tsv")

    /** Texts put back by a restore. Android lets only the texting app write its store, so Phone Guard keeps and shows these itself. */
    fun restoredTexts(c: Context): List<JSONObject> = try { BackupData.objects(JSONArray(restoredTextsFile(c).readText())) } catch (_: Exception) { emptyList() }

    /** Every text the child can see: the phone's store, the ones Phone Guard sent and the ones put back. Deleted ones and wake texts are left out. */
    private fun texts(c: Context): List<JSONObject> {
        val stored = ArrayList<JSONObject>()
        c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("address", "body", "date", "type"), null, null, "date DESC")?.use { cur ->
            while (stored.size < MAX_TEXTS && cur.moveToNext()) {
                val a = cur.getString(0) ?: continue; val body = cur.getString(1).orEmpty(); val type = cur.getInt(3)
                if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT || (type == 1 && WakeText.isWake(c, body))) continue
                stored += BackupData.text(a, body, cur.getLong(2), type != 1, type == Telephony.Sms.MESSAGE_TYPE_FAILED)
            }
        }
        val more = BackupData.newTexts(LauncherData.sentTexts(c) + restoredTexts(c), stored)
        return (stored + more).filter { !LauncherData.isDeleted(c, it.optString("g").ifEmpty { it.optString("a") }, it.optString("b"), it.optLong("d")) }
            .sortedBy { it.optLong("d") }.takeLast(MAX_TEXTS)
    }

    private fun ownContacts(c: Context): List<JSONObject> {
        val parents = ContactStore.parentIds(c)   // the parent's come back from the companion by themselves
        return LauncherData.contacts(c).filter { it.id !in parents }.map { BackupData.contact(it.name, it.numbers) }
    }

    private fun calls(c: Context): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        c.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE, CallLog.Calls.DURATION), null, null, CallLog.Calls.DATE + " DESC")?.use { cur ->
            while (out.size < MAX_CALLS && cur.moveToNext()) out += JSONObject().put("n", cur.getString(0).orEmpty()).put("t", cur.getLong(1)).put("y", cur.getInt(2)).put("s", cur.getLong(3))
        }
        return out.reversed()
    }

    /** The events typed on the phone (calendars kept only here; account and parent calendars come back by themselves). */
    private fun events(c: Context): List<CalEvent> = try {
        val cal = AndroidCalendar(c)
        val ids = ArrayList<Long>()
        c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
            CalendarContract.Calendars.ACCOUNT_TYPE + "=?", arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL), null)?.use { while (it.moveToNext()) ids += it.getLong(0) }
        if (ids.isEmpty()) emptyList() else {
            val found = ArrayList<Long>()
            c.contentResolver.query(CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events._ID),
                CalendarContract.Events.CALENDAR_ID + " IN (" + ids.joinToString(",") + ") AND " + CalendarContract.Events.DELETED + "=0", null, CalendarContract.Events._ID)?.use { while (it.moveToNext()) found += it.getLong(0) }
            found.takeLast(2000).mapNotNull { cal.detail(it) }
        }
    } catch (_: Exception) { emptyList() }

    private fun collect(c: Context): JSONObject {
        val alarms = AlarmStore.alarms(c); val clock = AlarmStore.prefs(c)
        return JSONObject().put("v", 1)
            .put("contacts", JSONArray(ownContacts(c)))
            .put("texts", JSONArray(texts(c)))
            .put("calls", JSONArray(calls(c)))
            .put("events", JSONArray(events(c).map { JSONObject().put("t", it.title).put("s", it.start).put("e", it.end).put("all", it.allDay).put("p", it.place).put("n", it.notes).put("r", it.repeat).put("m", it.reminder) }))
            .put("alarms", JSONObject().put("count", alarms.size).put("list", AlarmMath.encode(alarms)).put("volume", clock.volume).put("crescendo", clock.crescendo))
            .put("choices", BackupData.prefs(launcher(c).all, BackupData::isChoice))
            .put("speed", BackupData.prefs(kept(c).all) { it.startsWith("speed_") })
            .put("radio", BackupData.prefs(radio(c).all) { true })
            .put("words", try { wordsFile(c).readText() } catch (_: Exception) { "" })
    }

    // ---- putting it back -----------------------------------------------------------------------------------------

    private fun put(to: SharedPreferences, from: JSONObject?, replace: Boolean) {
        if (from == null) return
        val e = to.edit()
        for (k in from.keys()) {
            if (!replace && to.contains(k)) continue
            when (val v = BackupData.value(from.getJSONArray(k))) {
                is String -> if (!(k == "opt_calm_wall" && v == "photo")) e.putString(k, v)   // the photo itself is not in the backup
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
            }
        }
        e.apply()
    }

    /** Adds what is missing; the look and other choices go back to how they were. Returns how many of each were added. */
    private fun apply(c: Context, data: JSONObject): JSONObject {
        var contacts = 0; var calls = 0; var events = 0; var alarms = 0; var texts = 0
        val have = LauncherData.contacts(c).map { it.name to it.numbers }
        for (o in BackupData.newContacts(BackupData.objects(data.optJSONArray("contacts")), have)) if (ContactStore.add(c, o.getString("n"), BackupData.numbers(o))) contacts++

        try {
            val missing = BackupData.newTexts(BackupData.objects(data.optJSONArray("texts")), texts(c))
            if (missing.isNotEmpty()) restoredTextsFile(c).writeText(JSONArray(restoredTexts(c) + missing).toString())
            texts = missing.size
        } catch (e: Exception) { Log.log(c, "restore texts: ${e.javaClass.simpleName}") }

        try {
            val there = calls(c).map { it.optString("n") to it.optLong("t") }
            for (o in BackupData.newCalls(BackupData.objects(data.optJSONArray("calls")), there)) {
                c.contentResolver.insert(CallLog.Calls.CONTENT_URI, ContentValues().apply {
                    put(CallLog.Calls.NUMBER, o.optString("n")); put(CallLog.Calls.DATE, o.optLong("t")); put(CallLog.Calls.TYPE, o.optInt("y")); put(CallLog.Calls.DURATION, o.optLong("s")); put(CallLog.Calls.NEW, 0)
                })
                calls++
            }
        } catch (e: Exception) { Log.log(c, "restore calls: ${e.javaClass.simpleName}") }

        try {
            val there = events(c).map { it.title to it.start }.toSet()
            val cal = AndroidCalendar(c)
            for (o in BackupData.objects(data.optJSONArray("events"))) if (o.optString("t") to o.optLong("s") !in there) {
                cal.save(CalEvent(0, 0, o.optString("t"), o.optLong("s"), o.optLong("e"), o.optBoolean("all"), o.optString("p"), o.optString("n"), o.optString("r"), o.optInt("m", -1))); events++
            }
        } catch (e: Exception) { Log.log(c, "restore events: ${e.javaClass.simpleName}") }

        data.optJSONObject("alarms")?.let { a ->
            if (AlarmStore.alarms(c).isEmpty()) {
                val list = AlarmMath.decode(a.optString("list"))
                AlarmStore.savePrefs(c, ClockPrefs(a.optInt("volume", 5), a.optBoolean("crescendo"))); AlarmStore.saveAlarms(c, list); alarms = list.size
            }
        }
        put(launcher(c), data.optJSONObject("choices"), replace = true)
        put(kept(c), data.optJSONObject("speed"), replace = false)
        put(radio(c), data.optJSONObject("radio"), replace = false)
        val words = data.optString("words")
        if (words.isNotEmpty() && !wordsFile(c).exists()) { wordsFile(c).writeText(words); LearnedStore.reload() }
        return JSONObject().put("contacts", contacts).put("texts", texts).put("calls", calls).put("events", events).put("alarms", alarms)
    }
}
