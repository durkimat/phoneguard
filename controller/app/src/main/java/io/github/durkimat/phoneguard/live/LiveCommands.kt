package io.github.durkimat.phoneguard.live

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.telephony.TelephonyManager
import io.github.durkimat.phoneguard.Clock
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.Store
import io.github.durkimat.phoneguard.alarm.AlarmMath
import io.github.durkimat.phoneguard.alarm.AlarmStore
import io.github.durkimat.phoneguard.alarm.RingInfo
import io.github.durkimat.phoneguard.alarm.RingService
import io.github.durkimat.phoneguard.alarm.RingState
import io.github.durkimat.phoneguard.alarm.ToneStore
import io.github.durkimat.phoneguard.core.AppCmd
import io.github.durkimat.phoneguard.core.Engine
import io.github.durkimat.phoneguard.core.LiveRules
import io.github.durkimat.phoneguard.incall.CallState
import io.github.durkimat.phoneguard.notes.MessageAlert
import org.json.JSONObject
import java.time.ZoneId

/**
 * The two live commands from the companion, handled as soon as they arrive (not behind app downloads, Wi-Fi or battery rules):
 * "ring" sounds the phone for find my phone, and "message" shows a note over the home screen, alerts the way a text does (see
 * [MessageAlert]) and is listed in Notifications. Each command is handled once; its outcome goes back through `record`.
 */
object LiveCommands {
    /** The notification channel for messages. Its package is ours, so Notes lets it through (see NoteService). */
    const val CH_MSG = "pg_message"

    /** Handles the live commands in [jobs] that [handled] says are not done yet. `record` gets (id, "done" or "failed", detail). */
    fun run(c: Context, jobs: List<AppCmd>, handled: (String) -> Boolean, record: (String, String, String) -> Unit) {
        for (cmd in jobs) {
            if (!LiveRules.isLive(cmd.kind) || cmd.id.isEmpty() || handled(cmd.id)) continue
            val now = System.currentTimeMillis()
            val (status, detail) = try {
                if (cmd.kind == LiveRules.RING) ring(c, cmd, now) else message(c, cmd, now)
            } catch (e: Exception) { "failed" to e.javaClass.simpleName }
            record(cmd.id, status, detail)
            if (cmd.kind == LiveRules.MESSAGE) scrub(c, cmd.id) // the text is not kept in the stored settings once it is handled
        }
    }

    private fun ring(c: Context, cmd: AppCmd, now: Long): Pair<String, String> {
        LiveRules.ringRefusal(now - cmd.at, inCall(c), RingState.info != null)?.let { return "failed" to it }
        val secs = LiveRules.ringSeconds(cmd.seconds)
        FindPhoneVolume.remember(c)
        try {
            // the loudest tone (the high beep), at the top step of the alarm stream; the ring service plays it whatever the ringer or mode says
            RingService.start(c, RingInfo(LiveRules.RING, 0, "beep", "", vol = AlarmMath.MAX_VOLUME, secs = secs))
        } catch (e: Exception) { FindPhoneVolume.restore(c); throw e }
        Log.log(c, "find my phone: ringing for $secs s")
        return "done" to "rang"
    }

    private fun message(c: Context, cmd: AppCmd, now: Long): Pair<String, String> {
        LiveRules.messageRefusal(now - cmd.at, cmd.text)?.let { return "failed" to it }
        val title = LiveRules.fromLine(cmd.from)
        val text = LiveRules.clipText(cmd.text)
        MessageAlert.fire(c, ToneStore.SMS) // wakes the screen and plays the text alert, unless the ringer is silent
        postNote(c, cmd.id, title, text)
        MessageBox.offer(title, text)
        io.github.durkimat.phoneguard.launcher.LauncherActivity.showMessages()
        Log.log(c, "message shown") // never the text
        return "done" to "shown"
    }

    private fun postNote(c: Context, id: String, title: String, text: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MSG, "Messages from Home", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
        nm.notify(id, 0, Notification.Builder(c, CH_MSG).setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(title)
            .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setCategory(Notification.CATEGORY_MESSAGE).build())
    }

    private fun inCall(c: Context): Boolean = CallState.info != null || try {
        c.getSystemService(TelephonyManager::class.java).callState != TelephonyManager.CALL_STATE_IDLE
    } catch (_: Exception) { false }

    /** Removes the text of a handled message from the stored settings (the id and the rest stay). */
    private fun scrub(c: Context, id: String) {
        try {
            val text = Store.configText(c) ?: return
            val o = JSONObject(text)
            val list = o.optJSONArray("appCommands") ?: return
            for (i in 0 until list.length()) {
                val x = list.optJSONObject(i) ?: continue
                if (x.optString("id") == id && x.has("text")) x.put("text", "")
            }
            Store.setConfig(c, o.toString())
        } catch (_: Exception) { }
    }
}

/** Messages waiting to be shown over the home screen, in memory only: they go once shown (the Notifications entry stays until cleared). */
object MessageBox {
    private val queue = ArrayDeque<Pair<String, String>>()

    @Synchronized fun offer(title: String, text: String) { queue.addLast(title to text) }
    @Synchronized fun next(): Pair<String, String>? = queue.removeFirstOrNull()
}

/** Reads the status fields that go in each sync: charging, plug, net, alarm and ringer. Anything unreadable falls back to the quiet value. */
object LiveState {
    fun addTo(c: Context, s: JSONObject) {
        val plugged = try { c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0 } catch (_: Exception) { 0 }
        val ringer = try { c.getSystemService(AudioManager::class.java).ringerMode } catch (_: Exception) { AudioManager.RINGER_MODE_NORMAL }
        s.put("charging", LiveRules.charging(plugged)).put("plug", LiveRules.plugName(plugged))
        s.put("net", net(c)).put("alarm", alarm(c)).put("ringer", LiveRules.ringerName(ringer))
    }

    private fun net(c: Context): String = try {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        LiveRules.netName(caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true, caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true)
    } catch (_: Exception) { "none" }

    /** The earliest of: our own alarms (when this mode allows them), a snooze, and the system's next alarm clock. */
    private fun alarm(c: Context): Long = try {
        val now = Clock.now()
        val own = if (Engine.alarms(Store.config(c), now)) AlarmMath.nextFrom(AlarmStore.alarms(c), now, ZoneId.systemDefault()) else null
        val snooze = AlarmStore.snoozeAt(c).takeIf { it > 0 }
        val clock = c.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
        LiveRules.nextAlarm(now, listOfNotNull(own, snooze, clock))
    } catch (_: Exception) { 0L }
}

/**
 * The alarm-stream volume a ring turns up to full. The owner's level is written down first, so a restart in the middle of a ring can put
 * it back (see [restoreIfLeftOver]); a ring that ends normally puts it back at once.
 */
object FindPhoneVolume {
    private fun sp(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("findphone", Context.MODE_PRIVATE)

    fun remember(c: Context) {
        try {
            val p = sp(c)
            if (!p.contains("before")) p.edit().putInt("before", c.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)).commit()
        } catch (_: Exception) { }
    }

    fun restore(c: Context) {
        try {
            val p = sp(c)
            if (p.contains("before")) {
                c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, p.getInt("before", 0), 0)
                p.edit().remove("before").commit()
            }
        } catch (_: Exception) { }
    }

    /** At start-up, when no ring is going: a ring that a restart cut short leaves the alarm volume up, so it is put back. */
    fun restoreIfLeftOver(c: Context) { if (RingState.info == null) restore(c) }
}
