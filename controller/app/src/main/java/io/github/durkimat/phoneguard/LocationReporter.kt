package io.github.durkimat.phoneguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import io.github.durkimat.phoneguard.core.Engine
import io.github.durkimat.phoneguard.core.LocationPlan
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

/**
 * Position reports for HA, one setting per mode (see Config.location and Config.locEvery). Every N minutes an inexact wake-up asks
 * for one fix from the chosen provider (network for low accuracy, GPS for high) with a short timeout; "live" listens continuously.
 * Fixes wait in a small file and ride along with the next sync. The phone's own location switch is handled by [LocationLock].
 */
object LocationReporter {
    private const val KEEP = 600 // about 10 hours of live fixes
    private const val MAX_UPLOAD = 200 // about 15 KB per sync
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var live: LocationListener? = null
    private var lastLiveSave = 0L
    private var lastLiveSync = 0L

    private fun dir(c: Context) = c.createDeviceProtectedStorageContext()
    private fun file(c: Context) = File(dir(c).filesDir, "fixes.log")
    private fun sp(c: Context) = dir(c).getSharedPreferences("locrep", Context.MODE_PRIVATE)
    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 3, Intent(c, AlarmReceiver::class.java).putExtra("kind", "loc"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun provider(mode: String) = if (mode == "gps") LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER

    private fun boot(c: Context) = try { android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0) } catch (_: Exception) { 0 }

    /** The next wake-up, [inMs] from now, noted so that a chain of them that has stopped can be seen. */
    private fun wake(c: Context, inMs: Long) {
        val at = System.currentTimeMillis() + inMs
        sp(c).edit().putLong("due", at).apply()
        c.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c))
    }

    /**
     * Called whenever the mode's settings are evaluated (at least every half hour, and after a restart or an update): set the
     * schedule up, change it, switch it off, or put it back if it has stopped (see [LocationPlan]).
     */
    @Synchronized
    fun apply(c: Context, mode: String, everyMin: Int) {
        val p = sp(c)
        val boot = boot(c)
        val saved = LocationPlan.Saved(p.getString("sched", null), p.getInt("boot", 0), p.getLong("due", 0))
        if (!LocationPlan.mustSetUp(saved, mode, everyMin, boot, System.currentTimeMillis(), live != null)) return
        val key = LocationPlan.key(mode, everyMin)
        p.edit().putString("sched", key).putInt("boot", boot).apply()
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c))
        stopLive(c)
        when {
            mode == "off" -> {}
            everyMin == 0 -> startLive(c, mode)
            else -> wake(c, 5_000)
        }
        Log.log(c, "location reports: $key" + if (saved.key == key) " (put back)" else "")
    }

    /** The wake-up: the next wake-up first (so that nothing that goes wrong here ends the chain), then one fix, then a sync to send it. */
    fun onAlarm(c: Context, pending: BroadcastReceiver.PendingResult?) {
        val eff = Engine.effective(Store.config(c), Store.boost(c), Clock.now())
        if (eff.location == "off" || eff.locEvery == 0) { pending?.finish(); return }
        wake(c, eff.locEvery * 60_000L)
        io.github.durkimat.phoneguard.net.RadioManager.begin(c, "location") // network position needs the radios; they rest again when this and the sync after it are done
        val done = { send(c, "location", pending); io.github.durkimat.phoneguard.net.RadioManager.end(c, "location") }
        try {
            val lm = c.getSystemService(LocationManager::class.java)
            val prov = provider(eff.location)
            if (!lm.isLocationEnabled || !lm.isProviderEnabled(prov)) { Log.log(c, "location: $prov is off"); done(); return }
            val cancel = CancellationSignal()
            var finished = false
            val finish = { synchronized(this) { if (!finished) { finished = true; done() } } }
            main.postDelayed({ cancel.cancel(); finish() }, if (prov == LocationManager.GPS_PROVIDER) 60_000L else 20_000L)
            lm.getCurrentLocation(prov, cancel, pool) { loc -> if (loc != null) record(c, loc, eff.location) else Log.log(c, "location: no fix from $prov"); finish() }
        } catch (e: Exception) { Log.log(c, "location failed: ${e.javaClass.simpleName} ${e.message}"); done() }
    }

    /** Sends what is waiting, to whichever the phone is connected to: the companion, or Home Assistant. */
    private fun send(c: Context, why: String, pending: BroadcastReceiver.PendingResult? = null) {
        if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(c)) io.github.durkimat.phoneguard.companion.WorkerLink.runAsync(c, why, pending)
        else Link.runAsync(c, why, pending)
    }

    private fun startLive(c: Context, mode: String) {
        try {
            val lm = c.getSystemService(LocationManager::class.java)
            val l = LocationListener { loc ->
                val now = System.currentTimeMillis()
                if (now - lastLiveSave >= 5_000) { lastLiveSave = now; record(c, loc, mode) }
                // the companion is sent live positions once a minute, which keeps well within its free allowance
                val gap = if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(c)) 60_000L else 30_000L
                if (now - lastLiveSync >= gap) { lastLiveSync = now; send(c, "location live") }
            }
            lm.requestLocationUpdates(provider(mode), 1_000L, 0f, l, Looper.getMainLooper())
            live = l
        } catch (e: Exception) { Log.log(c, "live location failed: ${e.javaClass.simpleName} ${e.message}") }
    }

    private fun stopLive(c: Context) {
        live?.let { try { c.getSystemService(LocationManager::class.java).removeUpdates(it) } catch (_: Exception) { } }
        live = null
    }

    @Synchronized
    private fun record(c: Context, loc: Location, mode: String) {
        try {
            val line = JSONArray().put(System.currentTimeMillis()).put(loc.latitude).put(loc.longitude).put(loc.accuracy.toDouble()).put(loc.provider ?: "?").put(mode)
            val f = file(c)
            f.appendText(line.toString() + "\n")
            val lines = f.readLines()
            if (lines.size > KEEP) f.writeText(lines.takeLast(KEEP).joinToString("\n") + "\n")
        } catch (e: Exception) { Log.log(c, "location save failed: ${e.javaClass.simpleName}") }
    }

    /** Fixes not yet sent (oldest first); call [commit] once HA answered. */
    @Synchronized
    fun pending(c: Context): JSONArray {
        val out = JSONArray()
        try {
            val p = sp(c); val since = p.getLong("uploaded", 0)
            var last = since
            file(c).takeIf { it.exists() }?.forEachLine { l ->
                try { val a = JSONArray(l); val t = a.getLong(0); if (t > since && out.length() < MAX_UPLOAD) { out.put(a); last = t } } catch (_: Exception) { }
            }
            p.edit().putLong("inflight", last).apply()
        } catch (_: Exception) { }
        return out
    }

    @Synchronized
    fun commit(c: Context) { val p = sp(c); p.edit().putLong("uploaded", p.getLong("inflight", p.getLong("uploaded", 0))).apply() }
}
