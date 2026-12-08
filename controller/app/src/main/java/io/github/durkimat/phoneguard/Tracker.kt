package io.github.durkimat.phoneguard

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.location.GnssStatus
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import io.github.durkimat.phoneguard.companion.WorkerLink
import io.github.durkimat.phoneguard.core.FollowPlan
import io.github.durkimat.phoneguard.core.LocationPick
import io.github.durkimat.phoneguard.net.RadioManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Track now": while a parent's request runs, every source of position listens, the phone is held awake, Wi-Fi and mobile data are kept on (see
 * RadioPolicy), and a small signed update goes to the companion every [SEND_MS]. Each answer can extend or stop it. It works whatever the mode says
 * about location, and ends by itself on time. The rules are [FollowPlan]; positions wait with the ordinary reports until the companion has them.
 */
object Tracker {
    private const val SEND_MS = 15_000L
    private const val KEEP_MS = 10_000L // one position kept in this time
    private const val QUIET_MS = 60_000L // with nothing new for this long, say why
    private const val END_ALARM = 5 // its own number on AlarmReceiver (TimerIdGuardTest)

    private val main = Handler(Looper.getMainLooper())
    private var listeners: List<LocationListener> = emptyList()
    private var satellites: GnssStatus.Callback? = null
    private var tick: Runnable? = null
    private var awake: PowerManager.WakeLock? = null
    private var runningMins = 0
    private var runningId = ""
    @Volatile private var lastKept = 0L
    @Volatile private var lastGps = 0L
    @Volatile private var lastNote = 0L
    @Volatile private var sky: LocationPick.Sky? = null // since the last note

    private fun sp(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("follow", Context.MODE_PRIVATE)

    private fun load(c: Context): FollowPlan.State {
        val p = sp(c)
        val id = p.getString("id", null)
        return FollowPlan.State(id?.let { FollowPlan.Run(it, p.getLong("started", 0), p.getInt("mins", 0)) },
            p.getString("over", "").orEmpty().split(',').filter { it.isNotEmpty() })
    }

    /** Saves the new state; a run that has just ended is kept until the companion has been told. */
    private fun save(c: Context, r: FollowPlan.Result) {
        val e = sp(c).edit().putString("over", r.state.over.joinToString(","))
        val run = r.state.run
        if (run == null) e.remove("id").remove("started").remove("mins") else e.putString("id", run.id).putLong("started", run.startedAt).putInt("mins", run.mins)
        r.ended?.let { e.putString("doneId", it.id).putLong("doneRan", FollowPlan.ranMs(it, System.currentTimeMillis()) / 1000) }
        e.apply()
    }

    fun active(c: Context): Boolean = load(c).run?.let { FollowPlan.leftMs(it, System.currentTimeMillis()) > 0 } == true

    /** The companion's word from a reply: start, extend or stop. Follow it with [reconcile]. */
    @Synchronized
    fun command(c: Context, o: JSONObject) {
        val before = load(c)
        val r = FollowPlan.apply(before, FollowPlan.Command(o.optString("id"), o.optInt("mins", 0), o.optBoolean("stop", false)), System.currentTimeMillis())
        if (r.state != before) { save(c, r); Log.log(c, "track now: " + (r.state.run?.let { "${it.mins} min in all" } ?: "stop")) }
    }

    /** What to tell the companion now: tracking with the time left, or that a run has ended; null when there is neither. */
    @Synchronized
    fun report(c: Context): JSONObject? {
        val now = System.currentTimeMillis()
        val run = load(c).run
        if (run != null && FollowPlan.leftMs(run, now) > 0) return JSONObject().put("id", run.id).put("state", "on").put("left", FollowPlan.leftMs(run, now) / 1000).put("ran", FollowPlan.ranMs(run, now) / 1000)
        val p = sp(c)
        val done = p.getString("doneId", null) ?: return null
        return JSONObject().put("id", done).put("state", "done").put("left", 0).put("ran", p.getLong("doneRan", 0))
    }

    /** The companion answered a message that carried [sent]: an end it has heard of need not be said again. */
    @Synchronized
    fun told(c: Context, sent: JSONObject?) {
        if (sent?.optString("state") == "done" && sp(c).getString("doneId", null) == sent.optString("id")) sp(c).edit().remove("doneId").remove("doneRan").apply()
    }

    /**
     * Makes what is running match what is wanted: starts, follows a new length, or ends (on time, or told to). Called at every evaluation (so after a
     * restart too), after the companion's word, on each tick, and by the alarm set for the end.
     */
    @Synchronized
    fun reconcile(context: Context) {
        val c = context.applicationContext
        val r = FollowPlan.expire(load(c), System.currentTimeMillis())
        if (r.ended != null) save(c, r)
        val run = r.state.run
        if (run == null) {
            if (runningId.isNotEmpty()) finish(c)
            return
        }
        if (runningId != run.id) { if (runningId.isNotEmpty()) halt(c); start(c, run) }
        else if (runningMins != run.mins) { runningMins = run.mins; hold(c, run); setEnd(c, run) }
    }

    private fun hold(c: Context, run: FollowPlan.Run) {
        val lock = awake ?: c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneguard:follow").apply { setReferenceCounted(false) }.also { awake = it }
        lock.acquire(FollowPlan.leftMs(run, System.currentTimeMillis()) + 60_000L)
    }

    private fun endAlarm(c: Context) = PendingIntent.getBroadcast(c, 5, Intent(c, AlarmReceiver::class.java).putExtra("kind", "follow"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun setEnd(c: Context, run: FollowPlan.Run) {
        val am = c.getSystemService(AlarmManager::class.java)
        val at = System.currentTimeMillis() + FollowPlan.leftMs(run, System.currentTimeMillis()) + 1_000L
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, endAlarm(c)) } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, endAlarm(c)) }
    }

    @SuppressLint("MissingPermission")
    private fun start(c: Context, run: FollowPlan.Run) {
        runningId = run.id; runningMins = run.mins
        LocationMark.tracking = true
        hold(c, run); setEnd(c, run)
        RadioManager.evaluate(c, "track now")
        val now = System.currentTimeMillis()
        lastKept = 0; lastGps = 0; lastNote = now; sky = null
        try {
            val lm = c.getSystemService(LocationManager::class.java)
            // the switch may be off (a mode with location off); Controller leaves it on while a run is active, this covers the start itself
            LocationLock.require(c)
            satellites = object : GnssStatus.Callback() {
                override fun onSatelliteStatusChanged(status: GnssStatus) { sky = LocationReporter.look(sky ?: LocationPick.Sky(), status) }
            }.also { try { lm.registerGnssStatusCallback(it, main) } catch (_: Exception) { } }
            listeners = LocationReporter.listen(c, LocationPick.GPS) { fix -> onFix(c, fix) }
        } catch (e: Exception) { Log.log(c, "track now: could not listen: ${e.javaClass.simpleName} ${e.message}") }
        var beat = 0L
        val t = object : Runnable {
            override fun run() {
                if (runningId.isEmpty()) return
                val wanted = load(c).run
                if (wanted == null || FollowPlan.leftMs(wanted, System.currentTimeMillis()) <= 0) { ended(c); return }
                note(c)
                WorkerLink.followAsync(c)
                beat++
                // a Wi-Fi scan about every 30 s (Android's limit for a foreground app is four in two minutes): see LocationReporter.freshScan
                if (beat % (30_000L / SEND_MS).coerceAtLeast(1) == 0L) io.github.durkimat.phoneguard.net.WifiControl.scan(c)
                if (listeners.isEmpty() && beat % 4 == 0L) try { LocationLock.require(c); listeners = LocationReporter.listen(c, LocationPick.GPS) { fix -> onFix(c, fix) } } catch (_: Exception) { }
                main.postDelayed(this, SEND_MS)
            }
        }
        io.github.durkimat.phoneguard.net.WifiControl.scan(c)
        tick = t; main.postDelayed(t, 2_000L) // soon, so the parent sees that it has started
        Log.log(c, "track now: started, ${run.mins} min")
    }

    private fun onFix(c: Context, fix: LocationPick.Fix) {
        val now = System.currentTimeMillis()
        if (!LocationPick.isFresh(fix, now - 30_000L)) return
        if (fix.provider == LocationPick.GPS) lastGps = now
        else if (!LocationPick.keepWhileFollowing(fix, lastGps, now)) return // GPS is answering: another source would only make the track jump
        if (now - lastKept < KEEP_MS) return
        lastKept = now
        LocationReporter.record(c, fix, "track")
        if (now - lastNote >= QUIET_MS) {
            lastNote = now
            LocationReporter.recordTry(c, JSONObject().put("t", now).put("mode", "gps").put("r", "fresh").put("prov", fix.provider).put("acc", Math.round(fix.acc)).put("taken", fix.takenAt).put("src", LocationReporter.sourcesNow(c)))
        }
    }

    /** With nothing new for a while, the parent is told why. */
    private fun note(c: Context) {
        val now = System.currentTimeMillis()
        if (now - maxOf(lastKept, lastNote) < QUIET_MS) return
        lastNote = now
        val lm = c.getSystemService(LocationManager::class.java)
        val on = try { lm.isLocationEnabled } catch (_: Exception) { false }
        val src = LocationReporter.sourcesNow(c)
        val why = LocationPick.reason(LocationReporter.permitted(c, LocationPick.GPS), on, src.keys().asSequence().associateWith { src.getString(it) })
        val o = JSONObject().put("t", now).put("mode", "gps").put("r", "none").put("why", why).put("secs", (now - lastKept.coerceAtLeast(load(c).run?.startedAt ?: now)) / 1000).put("src", src)
        sky?.let { LocationReporter.addSky(o, it) }; sky = null
        LocationReporter.recordTry(c, o)
    }

    /** Stops listening and holding the phone awake, without saying anything. */
    private fun halt(c: Context) {
        tick?.let { main.removeCallbacks(it) }; tick = null
        val lm = c.getSystemService(LocationManager::class.java)
        listeners.forEach { try { lm.removeUpdates(it) } catch (_: Exception) { } }; listeners = emptyList()
        satellites?.let { try { lm.unregisterGnssStatusCallback(it) } catch (_: Exception) { } }; satellites = null
        c.getSystemService(AlarmManager::class.java).cancel(endAlarm(c))
        try { awake?.let { if (it.isHeld) it.release() } } catch (_: Exception) { }
        runningId = ""; runningMins = 0
        LocationMark.tracking = false
    }

    private fun finish(c: Context) {
        halt(c)
        Log.log(c, "track now: ended")
        // a full check-in says it has ended (with any positions still waiting), with the radios given time for it; then the usual rules return
        WorkerLink.runAsync(c, "tracking ended")
        RadioManager.evaluate(c, "track now ended")
        Controller.evaluateAsync(c, "tracking ended")
    }

    /** The time is up (the tick or the end alarm found it so). */
    fun ended(c: Context) = reconcile(c)

    /** The phone is no longer the parent's: nothing is tracked and nothing is left to say. */
    @Synchronized
    fun clear(c: Context) { if (runningId.isNotEmpty()) halt(c.applicationContext); sp(c).edit().clear().apply() }
}
