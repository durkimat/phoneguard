package io.github.durkimat.phoneguard.net

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import io.github.durkimat.phoneguard.AlarmReceiver
import io.github.durkimat.phoneguard.Clock
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.Store
import io.github.durkimat.phoneguard.core.CheckWindow
import io.github.durkimat.phoneguard.core.Engine
import io.github.durkimat.phoneguard.core.RadioInputs
import io.github.durkimat.phoneguard.core.RadioEntry
import io.github.durkimat.phoneguard.core.RadioIntent
import io.github.durkimat.phoneguard.core.RadioLog
import io.github.durkimat.phoneguard.core.RadioPolicy
import io.github.durkimat.phoneguard.core.RadioWanted
import io.github.durkimat.phoneguard.incall.CallState
import io.github.durkimat.phoneguard.music.Radio
import java.util.concurrent.Executors

/**
 * Wi-Fi, Bluetooth and mobile data off while the phone is locked and unused, back on at unlock (as the child had them) and for short
 * check-in windows (the HA sync, a position report, a WhatsApp check). The decision itself is [RadioPolicy]; this class gathers what it
 * needs from the phone and applies the answer. See docs/radios-per-mode.md.
 */
object RadioManager {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "radio-manager") }
    /** The check-in window: how long the radios stay up for the jobs running (guarded by itself). */
    private val window = CheckWindow()
    @Volatile private var windowJob = ""
    @Volatile private var screenOffAt = 0L
    /** The last moment the phone was seen unlocked and in use; the rest period counts from the later of this and the screen going off, so a delayed screen-off broadcast cannot restart it. */
    @Volatile private var lastUseAt = 0L
    private val holds = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val cmdAt = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private val bootAt = SystemClock.elapsedRealtime()

    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("radios", Context.MODE_PRIVATE)

    // ---- what the child wants ------------------------------------------------------------------

    /** What the child wants. The first time we look, it is simply how the radios are now (so nothing the child had switched off is switched on). */
    fun intent(c: Context): RadioIntent {
        val p = prefs(c)
        if (!p.contains("seeded")) p.edit().putBoolean("wifi", WifiControl.enabled(c)).putBoolean("bt", BluetoothControl.enabled(c)).putBoolean("data", true).putBoolean("seeded", true).apply()
        return RadioIntent(p.getBoolean("wifi", true), p.getBoolean("bt", true), p.getBoolean("data", true))
    }

    private fun saveIntent(c: Context, radio: String, on: Boolean) { prefs(c).edit().putBoolean(radio, on).apply() }

    /** The child switched a radio in our screens (or Android reported a change we did not make): remember it, and for our screens act on it now. */
    fun userSet(c: Context, radio: String, on: Boolean) {
        saveIntent(c, radio, on)
        worker.execute { apply(c.applicationContext, radio, on, "child") ; evaluateNow(c.applicationContext, "child switched $radio") }
    }

    /** Android told us a radio changed state; if we did not just do it ourselves, it was the child (in Android's settings): that is the new intent. */
    fun onExternalState(c: Context, radio: String, on: Boolean) {
        // only a person using the phone can have done it: while it is locked or just started, a change is ours or the system's
        val pm = c.getSystemService(PowerManager::class.java); val kg = c.getSystemService(KeyguardManager::class.java)
        if (!pm.isInteractive || kg.isKeyguardLocked) { evaluate(c, "radio changed"); return } // a radio that came back by itself is rested again, and the diary sees it
        if (SystemClock.elapsedRealtime() - bootAt < 60_000L) return
        val mine = cmdAt[radio]
        if (mine != null && System.currentTimeMillis() - mine.second < 20_000) return // within a moment of our own change, either way
        if (intent(c).let { if (radio == "wifi") it.wifi else if (radio == "bt") it.bt else it.data } != on) {
            saveIntent(c, radio, on); Log.log(c, "radios: $radio switched ${if (on) "on" else "off"} by the child")
        }
    }

    // ---- what the phone is doing ---------------------------------------------------------------

    fun onScreenOff(c: Context) { screenOffAt = System.currentTimeMillis(); evaluate(c, "screen off") }
    fun onScreenOn(c: Context) { evaluate(c, "screen on") }
    fun onUnlock(c: Context) { screenOffAt = 0; lastUseAt = System.currentTimeMillis(); evaluate(c, "unlock") }

    /** Keep the radios on for this long because something needs them (a download, an update). */
    fun holdFor(c: Context, key: String, ms: Long) { holds[key] = System.currentTimeMillis() + ms; evaluate(c, "hold $key") }

    /** A job that needs the network starts and may take [forMs]: open (or extend) a check-in window. Call [end] when it is done. */
    fun begin(c: Context, why: String, forMs: Long = CheckWindow.DEFAULT_MS) {
        synchronized(window) { window.begin(System.currentTimeMillis(), forMs) }
        windowJob = why
        evaluate(c, "window: $why")
    }

    fun end(c: Context, why: String) {
        if (synchronized(window) { window.end(System.currentTimeMillis()) }) evaluate(c, "window done: $why")
    }

    /**
     * Fail safe for a job that cannot reach the internet (the companion sync, after a pairing or any check-in): mobile data is switched on and kept on as
     * the wanted state, so the phone is never left unreachable by its own radio rules. Blocking only for the Android call; use off the main thread.
     */
    fun ensureReachable(c: Context, why: String) {
        val app = c.applicationContext
        if (!dataSupported(app)) return
        saveIntent(app, "data", true)
        if (!dataOn(app)) { Log.log(app, "radios: no network for $why, mobile data switched on"); apply(app, "data", true, why) }
    }

    /** Waits (off the main thread) until some network is up, for a job that has just opened a window. True if there is one. */
    fun awaitNetwork(c: Context, timeoutMs: Long): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val until = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            if (try { cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true } catch (_: Exception) { false }) return true
            if (SystemClock.elapsedRealtime() >= until) return false
            try { Thread.sleep(500) } catch (_: InterruptedException) { return false }
        }
    }

    fun dataSupported(c: Context): Boolean = try { c.getSystemService(TelephonyManager::class.java).simState == TelephonyManager.SIM_STATE_READY } catch (_: Exception) { false }

    /** Mobile data as the phone really has it (per subscription), not the old global setting, which stays 0 on some phones while data works. */
    fun dataOn(c: Context): Boolean = try { c.getSystemService(TelephonyManager::class.java).isDataEnabled } catch (_: Exception) {
        try { Settings.Global.getInt(c.contentResolver, "mobile_data", 1) == 1 } catch (_: Exception) { true }
    }

    /** What the phone looks like now: the decision's inputs, and what the diary needs to explain the answer. */
    private data class Seen(val inputs: RadioInputs, val modeRests: Boolean, val live: Boolean, val heldBy: String?)

    private fun look(c: Context, now: Long): Seen {
        val cfg = Store.config(c)
        val eff = Engine.effective(cfg, Store.boost(c), Clock.now())
        val pm = c.getSystemService(PowerManager::class.java)
        val kg = c.getSystemService(KeyguardManager::class.java)
        val inUse = pm.isInteractive && !kg.isKeyguardLocked
        val live = eff.location != "off" && eff.locEvery == 0
        val bat = c.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val charging = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val call = CallState.info != null || try { c.getSystemService(TelephonyManager::class.java).callState != TelephonyManager.CALL_STATE_IDLE } catch (_: Exception) { false }
        val music = Radio.playing || try { c.getSystemService(android.media.AudioManager::class.java).isMusicActive } catch (_: Exception) { false }
        holds.entries.removeIf { it.value < now }
        val heldBy = when {
            charging -> "charging"
            call -> "a call"
            music -> "music or sound playing"
            io.github.durkimat.phoneguard.music.HomeLibrary.copying -> "copying music"
            holds.isNotEmpty() -> holds.keys.sorted().joinToString(", ")
            SystemClock.elapsedRealtime() - bootAt < 60_000L -> "just started"
            else -> null
        }
        val grace = Engine.modeDef(cfg, eff.modeId).radiosAfterSec * 1000L
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val wifiConnected = try { cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } catch (_: Exception) { false }
        if (inUse) lastUseAt = now
        val since = maxOf(screenOffAt, lastUseAt)
        val off = if (inUse) 0L else if (since == 0L) grace else now - since
        val i = RadioInputs(
            sleepEnabled = eff.radiosSleep && !live, inUse = inUse, offForMs = off, graceMs = grace, hold = heldBy != null,
            windowOpen = synchronized(window) { window.open(now) }, windowAgeMs = synchronized(window) { now - window.start }, wifiConnected = wifiConnected,
            locationReporting = eff.location != "off", dataSupported = dataSupported(c), intent = intent(c), tracking = io.github.durkimat.phoneguard.Tracker.active(c),
        )
        return Seen(i, eff.radiosSleep, live, heldBy)
    }

    // ---- deciding and applying -----------------------------------------------------------------

    fun evaluate(c: Context, why: String) {
        val app = c.applicationContext
        // an alarm only keeps the phone awake until its receiver returns: hold it until the radios have been switched and noted
        val awake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneguard:radios").apply { setReferenceCounted(false); acquire(15_000L) }
        worker.execute {
            try { evaluateNow(app, why) } catch (e: Exception) { Log.log(app, "radios: ${e.javaClass.simpleName} ${e.message}") }
            finally { if (awake.isHeld) awake.release() }
        }
    }

    /** How long a switched radio takes to reach its new state, before the diary reads it back. */
    private const val SETTLE_MS = 3_000L

    private var lastLine = ""

    private fun evaluateNow(c: Context, why: String) {
        val now = System.currentTimeMillis()
        val seen = look(c, now)
        val i = seen.inputs
        val want = RadioPolicy.decide(i)
        val dry = Store.config(c)?.idleDryRun == true
        val wifi = WifiControl.enabled(c); val bt = BluetoothControl.enabled(c); val data = dataOn(c)
        val dataNow = if (i.dataSupported) data else want.data // without a SIM data is not ours to change, so it never counts as a difference
        val line = "radios: wifi ${if (wifi) "on" else "off"}->${if (want.wifi) "on" else "off"} bt ${if (bt) "on" else "off"}->${if (want.bt) "on" else "off"} data ${if (data) "on" else "off"}->${if (want.data) "on" else "off"}" +
            " ($why; sleeping=${RadioPolicy.sleeping(i)} window=${i.windowOpen} hold=${i.hold} inUse=${i.inUse}${if (dry) ", dry run" else ""})"
        if (wifi != want.wifi || bt != want.bt || dataNow != want.data) { if (line != lastLine) Log.log(c, line); lastLine = line }
        if (!dry) {
            if (wifi != want.wifi) apply(c, "wifi", want.wifi, why)
            if (bt != want.bt) apply(c, "bt", want.bt, why)
            if (data != want.data && i.dataSupported) apply(c, "data", want.data, why)
        }
        scheduleNext(c, i, now)
        val changed = !dry && (wifi != want.wifi || bt != want.bt || dataNow != want.data)
        if (changed) try { Thread.sleep(SETTLE_MS) } catch (_: InterruptedException) { }
        val dataSeen = if (!i.dataSupported) -1 else if (dataOn(c)) 1 else 0
        RadioDiary.note(c, RadioEntry(System.currentTimeMillis(), !i.inUse, WifiControl.enabled(c), BluetoothControl.enabled(c), dataSeen,
            RadioLog.why(i, seen.modeRests, seen.live, dry, seen.heldBy, windowJob)))
    }

    private fun apply(c: Context, radio: String, on: Boolean, why: String) {
        cmdAt[radio] = on to System.currentTimeMillis()
        when (radio) {
            "wifi" -> WifiControl.setEnabled(c, on)
            "bt" -> BluetoothControl.setEnabled(c, on)
            "data" -> try {
                try { c.getSystemService(TelephonyManager::class.java).setDataEnabled(on) } // MODIFY_PHONE_STATE, a privileged permission we hold
                catch (_: SecurityException) { Settings.Global.putInt(c.contentResolver, "mobile_data", if (on) 1 else 0) }
            } catch (e: Exception) { Log.log(c, "radios: mobile data: ${e.javaClass.simpleName}") }
        }
    }

    /** One alarm for whichever comes first: the end of the grace period, the Wi-Fi wait inside a window, or the end of the window. */
    private fun scheduleNext(c: Context, i: RadioInputs, now: Long) {
        var after: Long? = RadioPolicy.nextCheckMs(i)
        if (i.windowOpen) after = minOf(after ?: Long.MAX_VALUE, synchronized(window) { window.until } - now + 500)
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(c, 9, Intent(c, AlarmReceiver::class.java).putExtra("kind", "radio"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (after == null) { am.cancel(pi); return }
        val at = now + maxOf(after, 1_000L) + 250 // a little past the moment, so the wait is over when it is checked
        // an inexact alarm can be minutes late, too late for a delay of seconds; a recheck on something holding the radios on may drift
        if (!i.hold) try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); return } catch (_: SecurityException) { }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** What the decision sees right now, for a test (debug builds). */
    fun describe(c: Context): String { val i = look(c, System.currentTimeMillis()).inputs; return "$i => ${RadioPolicy.decide(i)} sleeping=${RadioPolicy.sleeping(i)}" }

    /** Registered once by the guard service: Android's own radio changes and the things that may start or stop a hold. */
    val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION -> when (i.getIntExtra(android.net.wifi.WifiManager.EXTRA_WIFI_STATE, -1)) {
                    android.net.wifi.WifiManager.WIFI_STATE_ENABLED -> onExternalState(c, "wifi", true)
                    android.net.wifi.WifiManager.WIFI_STATE_DISABLED -> onExternalState(c, "wifi", false)
                }
                android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED -> when (i.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1)) {
                    android.bluetooth.BluetoothAdapter.STATE_ON -> onExternalState(c, "bt", true)
                    android.bluetooth.BluetoothAdapter.STATE_OFF -> onExternalState(c, "bt", false)
                }
                else -> evaluate(c, (i.action ?: "?").substringAfterLast('.').lowercase())
            }
        }
    }
}
