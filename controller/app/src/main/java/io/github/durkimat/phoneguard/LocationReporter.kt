package io.github.durkimat.phoneguard

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import io.github.durkimat.phoneguard.core.CheckWindow
import io.github.durkimat.phoneguard.core.Engine
import io.github.durkimat.phoneguard.core.LocationPick
import io.github.durkimat.phoneguard.core.LocationPlan
import io.github.durkimat.phoneguard.core.Settle
import io.github.durkimat.phoneguard.net.RadioManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Position reports for the parent, one setting per mode (see Config.location and Config.locEvery). Every N minutes a wake-up searches for a position:
 * "gps" means the best available, GPS preferred (every source the phone has is asked, GPS for up to 90 s); "network" (low accuracy) never asks GPS.
 * **Every search is reported, found or not** (docs/location.md): a new position, else the newest one Android had kept (sent with the time it was really
 * taken), and always what happened and why. "live" listens continuously and says so when nothing arrives. Both wait in small files and ride along with
 * the next sync, so nothing is lost while the phone is offline. The phone's own location switch is handled by [LocationLock].
 */
object LocationReporter {
    private const val KEEP = 600 // about 10 hours of live fixes
    private const val KEEP_TRIES = 48 // half a day of quarter-hour reports
    private const val MAX_UPLOAD = 200 // about 15 KB per sync
    private const val LIVE_QUIET_MS = 5 * 60_000L
    private const val WAKE_MS = 5 * 60_000L // the longest the phone is held awake for one search and its sending
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var live: List<LocationListener> = emptyList()
    private var liveTick: Runnable? = null
    private var lastLiveSave = 0L
    private var lastLiveGps = 0L
    private var lastLiveSync = 0L
    private var lastLiveNote = 0L
    @Volatile private var searching = false

    private fun dir(c: Context) = c.createDeviceProtectedStorageContext()
    private fun file(c: Context) = File(dir(c).filesDir, "fixes.log")
    private fun triesFile(c: Context) = File(dir(c).filesDir, "loctries.log")
    private fun sp(c: Context) = dir(c).getSharedPreferences("locrep", Context.MODE_PRIVATE)
    // its own number: the companion's check-in has 3, and sharing it made each of the two timers replace the other (TimerIdGuardTest)
    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 4, Intent(c, AlarmReceiver::class.java).putExtra("kind", "loc"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun boot(c: Context) = try { android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0) } catch (_: Exception) { 0 }

    /** The next wake-up, [inMs] from now, noted so that a chain of them that has stopped can be seen. */
    private fun wake(c: Context, inMs: Long) {
        val at = System.currentTimeMillis() + inMs
        sp(c).edit().putLong("due", at).apply()
        val am = c.getSystemService(AlarmManager::class.java)
        // regular reports are started by the one sync timer (SyncClock); only a soon "first report" has a timer of its own
        if (inMs >= 60_000L) { am.cancel(alarm(c)); return }
        // exact: in deep sleep Android holds an inexact wake-up back to its rare maintenance windows (seen: 37 minutes late for a 2 minute report)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c)) }
        catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c)) }
    }

    /**
     * Called whenever the mode's settings are evaluated (at least every half hour, and after a restart or an update): set the
     * schedule up, change it, switch it off, or put it back if it has stopped (see [LocationPlan]).
     */
    @Synchronized
    fun apply(c: Context, mode: String, everyMin: Int) {
        val p = sp(c)
        val boot = boot(c)
        val app = BuildConfig.VERSION_NAME
        val saved = LocationPlan.Saved(p.getString("sched", null), p.getInt("boot", 0), p.getLong("due", 0), p.getString("app", "") ?: "")
        if (!LocationPlan.mustSetUp(saved, mode, everyMin, boot, System.currentTimeMillis(), live.isNotEmpty(), app)) return
        val key = LocationPlan.key(mode, everyMin)
        p.edit().putString("sched", key).putInt("boot", boot).putString("app", app).apply()
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c))
        stopLive(c)
        when {
            mode == "off" -> {}
            everyMin == 0 -> startLive(c.applicationContext, mode)
            else -> wake(c, 5_000)
        }
        Log.log(c, "location reports: $key" + if (saved.key == key) " (put back)" else "")
    }

    /**
     * The wake-up: the next wake-up first (so that nothing that goes wrong here ends the chain), then a search, then a sync to send what it found.
     * The broadcast is let go at once (Android gives it about a minute, less than a search) and the phone is held awake by a wake lock instead;
     * the radios are given the whole search and then the sending (see [CheckWindow]).
     */
    fun onAlarm(c: Context, pending: BroadcastReceiver.PendingResult?) {
        val app = c.applicationContext
        val eff = Engine.effective(Store.config(app), Store.boost(app), Clock.now())
        if (eff.location == "off" || eff.locEvery == 0) { pending?.finish(); return }
        wake(app, eff.locEvery * 60_000L)
        if (searching) { pending?.finish(); return } // intervals shorter than a search: the one running answers for both
        searching = true
        val awake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneguard:location").apply { setReferenceCounted(false); acquire(WAKE_MS) }
        RadioManager.begin(app, "location", LocationPick.searchMs(eff.location) + CheckWindow.AFTER_SEARCH_MS) // Wi-Fi helps the other sources; they rest again when this and the sending are done
        pending?.finish()
        search(app, eff.location) {
            searching = false
            // the sending opens its own time on the radios before the search lets go of them
            send(app, "location") { if (awake.isHeld) awake.release() }
            RadioManager.end(app, "location")
        }
    }

    internal fun look(sky: LocationPick.Sky, status: GnssStatus): LocationPick.Sky =
        sky.with((0 until status.satelliteCount).map { status.getCn0DbHz(it) }, (0 until status.satelliteCount).count { status.usedInFix(it) })

    internal fun addSky(note: JSONObject, sky: LocationPick.Sky) { note.put("seen", sky.listed).put("sig", sky.heard).put("top", sky.strongest).put("used", sky.used) }

    /** What each source asked in [mode] is: "on", "off" or "absent". */
    private fun sources(lm: LocationManager, mode: String): Map<String, String> = LocationPick.sources(mode).associateWith { name ->
        try {
            val prov = providerName(name)
            when {
                prov == null || !lm.allProviders.contains(prov) -> "absent"
                lm.isProviderEnabled(prov) -> "on"
                else -> "off"
            }
        } catch (_: Exception) { "absent" }
    }

    /** Android's name for a source; null for the combined one before Android 12, which has no such thing. */
    private fun providerName(name: String): String? = when (name) {
        LocationPick.GPS -> LocationManager.GPS_PROVIDER
        LocationPick.NETWORK -> LocationManager.NETWORK_PROVIDER
        else -> if (android.os.Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null
    }

    /** For the parent's page: which sources this phone has and whether they are on (all three, whatever the mode asks). */
    fun sourcesNow(c: Context): JSONObject {
        val out = JSONObject()
        try { sources(c.getSystemService(LocationManager::class.java), LocationPick.GPS).forEach { (k, v) -> out.put(k, v) } } catch (_: Exception) { }
        return out
    }

    internal fun permitted(c: Context, mode: String) = c.checkSelfPermission(
        if (mode == LocationPick.GPS) android.Manifest.permission.ACCESS_FINE_LOCATION else android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun fixOf(name: String, loc: Location): LocationPick.Fix {
        // when it was really taken: by its age on the phone's own running clock, which a wrong wall clock or the satellites' clock cannot skew
        val ageMs = if (loc.elapsedRealtimeNanos > 0) (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000 else System.currentTimeMillis() - loc.time
        return LocationPick.Fix(name, System.currentTimeMillis() - ageMs.coerceAtLeast(0), if (loc.hasAccuracy()) loc.accuracy else 10_000f, loc.latitude, loc.longitude)
    }

    /** One search for a position, [done] when it is over and what happened has been noted. */
    @SuppressLint("MissingPermission")
    /**
     * The Wi-Fi position needs a recent scan. Android lets the location service (in the background) scan only about every half hour, so between those it
     * can only say which mobile mast is near (seen on the J36: 5 km, against 6 m just after a scan). We run a foreground service, which Android allows
     * up to four scans in two minutes, and the results are shared with the location service. Asked twice: the radios may only just have woken.
     */
    fun freshScan(c: Context) {
        val app = c.applicationContext
        io.github.durkimat.phoneguard.net.WifiControl.scan(app)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ io.github.durkimat.phoneguard.net.WifiControl.scan(app) }, 25_000L)
    }

    private fun search(c: Context, mode: String, done: () -> Unit) {
        val started = System.currentTimeMillis()
        freshScan(c)
        val got = ArrayList<LocationPick.Fix>() // touched only on the pool's one thread
        var states: Map<String, String> = emptyMap()
        var sky: LocationPick.Sky? = null
        var over = false
        // a GPS search waits for its positions to settle (Settle): the good ones, and the first of them with when it arrived
        val good = ArrayList<LocationPick.Fix>()
        var first: LocationPick.Fix? = null
        var firstAt = 0L
        var agreed = false
        val listeners = ArrayList<LocationListener>()
        var satellites: GnssStatus.Callback? = null
        var timeout: Runnable? = null
        lateinit var finish: (String?) -> Unit
        finish = { failed ->
            if (!over) {
                over = true
                try {
                    timeout?.let { main.removeCallbacks(it) }
                    val lm = c.getSystemService(LocationManager::class.java)
                    listeners.forEach { try { lm.removeUpdates(it) } catch (_: Exception) { } }
                    satellites?.let { try { lm.unregisterGnssStatusCallback(it) } catch (_: Exception) { } }
                    val allowed = permitted(c, mode)
                    val switchedOn = try { lm.isLocationEnabled } catch (_: Exception) { false }
                    val fresh = Settle.choose(good) ?: LocationPick.bestFresh(got)
                    // nothing new: the newest Android has kept, from the sources this mode may use
                    val old = if (fresh != null || !allowed || !switchedOn) null else LocationPick.newestOld(LocationPick.sources(mode).mapNotNull { n ->
                        try { providerName(n)?.let { lm.getLastKnownLocation(it) }?.let { fixOf(n, it) } } catch (_: Exception) { null }
                    })
                    val note = JSONObject().put("t", System.currentTimeMillis()).put("mode", mode).put("secs", (System.currentTimeMillis() - started + 500) / 1000)
                    val why = failed ?: LocationPick.reason(allowed, switchedOn, states)
                    val best = fresh ?: old
                    note.put("r", if (fresh != null) "fresh" else if (old != null) "old" else "none")
                    if (fresh == null) note.put("why", why)
                    if (best != null) note.put("prov", best.provider).put("acc", Math.round(best.acc)).put("taken", best.takenAt)
                    sky?.let { addSky(note, it) }
                    // how the wait went, so that it can be judged: the first good position against the one sent
                    val one = first
                    val waited = if (one == null) 0L else (SystemClock.elapsedRealtime() - firstAt + 500) / 1000
                    if (one != null && fresh != null) note.put("settled", agreed)
                        .put("first", JSONObject().put("acc", Math.round(one.acc)).put("apart", Math.round(Settle.apart(one, fresh))).put("wait", waited))
                    note.put("src", JSONObject().also { o -> sources(lm, LocationPick.GPS).forEach { (k, v) -> o.put(k, v) } })
                    if (best != null) record(c, best, mode)
                    recordTry(c, note)
                    Log.log(c, "location: " + when {
                        fresh != null -> "new position from ${fresh.provider}, within ${Math.round(fresh.acc)} m"
                        old != null -> "nothing new ($why); sending the last known position, ${(System.currentTimeMillis() - old.takenAt) / 60_000} min old"
                        else -> "no position ($why)"
                    } + (if (one != null && fresh != null) ", ${if (agreed) "settled" else "not settled"} $waited s after the first (it claimed ${Math.round(one.acc)} m and was ${Math.round(Settle.apart(one, fresh))} m from this one)" else "") +
                        (sky?.let { ", satellites listed ${it.listed}, with a signal ${it.heard} (strongest ${it.strongest} dB-Hz), used ${it.used}" } ?: ""))
                } catch (e: Exception) { Log.log(c, "location: finishing failed ${e.javaClass.simpleName} ${e.message}") }
                finally { done() }
            }
        }
        pool.execute {
            try {
                val lm = c.getSystemService(LocationManager::class.java)
                states = sources(lm, mode)
                if (!permitted(c, mode) || !lm.isLocationEnabled || states.values.none { it == "on" }) { finish(null); return@execute }
                if (mode == LocationPick.GPS && states[LocationPick.GPS] == "on") {
                    sky = LocationPick.Sky()
                    satellites = object : GnssStatus.Callback() {
                        override fun onSatelliteStatusChanged(status: GnssStatus) { sky = look(sky ?: LocationPick.Sky(), status) }
                    }.also { try { lm.registerGnssStatusCallback(pool, it) } catch (_: Exception) { sky = null } }
                }
                for (name in states.filterValues { it == "on" }.keys) {
                    val listener = LocationListener { loc ->
                        if (!over) {
                            val f = fixOf(name, loc)
                            if (LocationPick.isFresh(f, started)) {
                                got.add(f)
                                if (mode != LocationPick.GPS) { if (LocationPick.enough(mode, f)) finish(null) }
                                else if (LocationPick.enough(mode, f)) {
                                    val now = SystemClock.elapsedRealtime()
                                    if (first == null) { first = f; firstAt = now }
                                    good.add(f)
                                    if (Settle.settled(good, now - firstAt)) { agreed = true; finish(null) }
                                }
                            }
                        }
                    }
                    try {
                        // updates, not a one-off request: Android ends a one-off request after 30 s, too soon for GPS starting cold
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            val quality = if (mode == LocationPick.GPS) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_LOW_POWER
                            lm.requestLocationUpdates(providerName(name)!!, LocationRequest.Builder(1_000L).setQuality(quality).build(), pool, listener)
                        } else lm.requestLocationUpdates(providerName(name)!!, 1_000L, 0f, pool, listener)
                        listeners.add(listener)
                    } catch (e: Exception) { Log.log(c, "location: $name would not start: ${e.javaClass.simpleName}") }
                }
                timeout = Runnable { pool.execute { finish(null) } }.also { main.postDelayed(it, LocationPick.searchMs(mode)) }
            } catch (e: Exception) { Log.log(c, "location failed: ${e.javaClass.simpleName} ${e.message}"); finish("error") }
        }
    }

    /** Sends what is waiting, to whichever the phone is connected to: the companion, or Home Assistant. */
    private fun send(c: Context, why: String, done: () -> Unit = {}) {
        if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(c)) io.github.durkimat.phoneguard.companion.WorkerLink.runAsync(c, why, null, done)
        else Link.runAsync(c, why, null, done)
    }

    /** Listens to every source [mode] may use until the listeners are removed; each position arrives on the main thread. */
    @SuppressLint("MissingPermission")
    internal fun listen(c: Context, mode: String, onFix: (LocationPick.Fix) -> Unit): List<LocationListener> {
        val lm = c.getSystemService(LocationManager::class.java)
        return sources(lm, mode).filterValues { it != "absent" }.keys.mapNotNull { name ->
            val l = LocationListener { loc -> onFix(fixOf(name, loc)) }
            try { lm.requestLocationUpdates(providerName(name)!!, 1_000L, 0f, l, Looper.getMainLooper()); l }
            catch (e: Exception) { Log.log(c, "location: $name would not start: ${e.javaClass.simpleName}"); null }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLive(c: Context, mode: String) {
        try {
            val lm = c.getSystemService(LocationManager::class.java)
            lastLiveSave = System.currentTimeMillis(); lastLiveGps = 0; lastLiveNote = 0
            live = listen(c, mode) { onLive(c, mode, it) }
            LocationMark.live = live.isNotEmpty()
            // live reports say when nothing is arriving, too
            val tick = object : Runnable {
                override fun run() {
                    val now = System.currentTimeMillis()
                    if (now - lastLiveSave >= LIVE_QUIET_MS && now - lastLiveNote >= LIVE_QUIET_MS) {
                        lastLiveNote = now
                        val on = try { lm.isLocationEnabled } catch (_: Exception) { false }
                        recordTry(c, JSONObject().put("t", now).put("mode", mode).put("r", "none").put("why", LocationPick.reason(permitted(c, mode), on, sources(lm, mode)))
                            .put("secs", (now - lastLiveSave) / 1000).put("src", sourcesNow(c)))
                        send(c, "location live")
                    }
                    main.postDelayed(this, 60_000L)
                }
            }
            liveTick = tick; main.postDelayed(tick, 60_000L)
        } catch (e: Exception) { Log.log(c, "live location failed: ${e.javaClass.simpleName} ${e.message}") }
    }

    private fun onLive(c: Context, mode: String, fix: LocationPick.Fix) {
        val now = System.currentTimeMillis()
        if (!LocationPick.isFresh(fix, now - 60_000L)) return
        if (fix.provider == LocationPick.GPS) lastLiveGps = now
        else if (mode == LocationPick.GPS && !LocationPick.keepWhileFollowing(fix, lastLiveGps, now)) return // GPS is answering: another source would only make the track jump
        if (now - lastLiveSave >= 5_000) {
            lastLiveSave = now; record(c, fix, mode)
            if (now - lastLiveNote >= LIVE_QUIET_MS) { lastLiveNote = now; recordTry(c, JSONObject().put("t", now).put("mode", mode).put("r", "fresh").put("prov", fix.provider).put("acc", Math.round(fix.acc)).put("taken", fix.takenAt).put("src", sourcesNow(c))) }
        }
        // the companion is sent live positions once a minute, which keeps well within its free allowance
        val gap = if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(c)) 60_000L else 30_000L
        if (now - lastLiveSync >= gap) { lastLiveSync = now; send(c, "location live") }
    }

    private fun stopLive(c: Context) {
        liveTick?.let { main.removeCallbacks(it) }; liveTick = null
        live.forEach { try { c.getSystemService(LocationManager::class.java).removeUpdates(it) } catch (_: Exception) { } }
        live = emptyList()
        LocationMark.live = false
    }

    /**
     * Keeps a position: [when it was taken, latitude, longitude, accuracy, source, mode, when it was kept]. The last is what the sending counts by,
     * because an old position can be kept after newer ones were sent. A position already kept is not kept again.
     */
    @Synchronized
    internal fun record(c: Context, fix: LocationPick.Fix, mode: String) {
        try {
            val p = sp(c)
            if (Math.abs(fix.takenAt - p.getLong("lastTaken", 0)) < 1_000L) return
            val kept = nextStamp(p, "lastKept")
            val line = JSONArray().put(fix.takenAt).put(fix.lat).put(fix.lon).put(fix.acc.toDouble()).put(fix.provider).put(mode).put(kept)
            append(file(c), line.toString(), KEEP)
            p.edit().putLong("lastTaken", fix.takenAt).apply()
        } catch (e: Exception) { Log.log(c, "location save failed: ${e.javaClass.simpleName}") }
    }

    @Synchronized
    internal fun recordTry(c: Context, note: JSONObject) {
        try { append(triesFile(c), note.put("k", nextStamp(sp(c), "lastTryKept")).toString(), KEEP_TRIES) }
        catch (e: Exception) { Log.log(c, "location note failed: ${e.javaClass.simpleName}") }
    }

    /** The time now, but always later than the last one given. */
    private fun nextStamp(p: android.content.SharedPreferences, key: String): Long {
        val t = maxOf(System.currentTimeMillis(), p.getLong(key, 0) + 1); p.edit().putLong(key, t).apply(); return t
    }

    private fun append(f: File, line: String, keep: Int) {
        f.appendText(line + "\n")
        val lines = f.readLines()
        if (lines.size > keep) f.writeText(lines.takeLast(keep).joinToString("\n") + "\n")
    }

    /** Fixes not yet sent (oldest first); call [commit] once the parent's end answered. */
    @Synchronized
    fun pending(c: Context): JSONArray = unsent(c, file(c), "uploaded", "inflight", MAX_UPLOAD) { l -> JSONArray(l).let { a -> a to if (a.length() > 6) a.getLong(6) else a.getLong(0) } }

    /** What happened at each search, not yet sent. */
    @Synchronized
    fun pendingTries(c: Context): JSONArray = unsent(c, triesFile(c), "triesUploaded", "triesInflight", KEEP_TRIES) { l -> JSONObject(l).let { it to it.getLong("k") } }

    private fun unsent(c: Context, f: File, done: String, inflight: String, max: Int, read: (String) -> Pair<Any, Long>): JSONArray {
        val out = JSONArray()
        try {
            val p = sp(c); val since = p.getLong(done, 0)
            var last = since
            f.takeIf { it.exists() }?.forEachLine { l ->
                try { val (item, kept) = read(l); if (kept > since && out.length() < max) { out.put(item); last = kept } } catch (_: Exception) { }
            }
            p.edit().putLong(inflight, last).apply()
        } catch (_: Exception) { }
        return out
    }

    @Synchronized
    fun commit(c: Context) {
        val p = sp(c)
        p.edit().putLong("uploaded", p.getLong("inflight", p.getLong("uploaded", 0))).putLong("triesUploaded", p.getLong("triesInflight", p.getLong("triesUploaded", 0))).apply()
    }
}
