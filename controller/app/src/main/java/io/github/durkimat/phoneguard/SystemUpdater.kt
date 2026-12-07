package io.github.durkimat.phoneguard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.os.UpdateEngine
import android.os.UpdateEngineCallback
import android.telecom.TelecomManager
import io.github.durkimat.phoneguard.core.SystemInfo
import io.github.durkimat.phoneguard.core.SystemJob
import io.github.durkimat.phoneguard.core.SystemStatus
import io.github.durkimat.phoneguard.core.SystemUpdate
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installs a new system image sent by the companion (docs/system-updates.md): download to /data/ota_package, check it, hand it to Android's
 * update_engine (which checks the signature and writes the spare slot), then restart when the phone is not being used. Android itself goes back to
 * the old system if the new one does not start. Only an image built with our rules can do this: elsewhere nothing is reported and nothing offered.
 */
object SystemUpdater {
    private const val DIR = "/data/ota_package"
    private const val FILE = "$DIR/phoneguard-update.zip"
    private val working = AtomicBoolean(false)
    @Volatile private var screenOffSince = 0L

    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("sysupdate", Context.MODE_PRIVATE)
    fun status(c: Context): SystemStatus? = SystemStatus.parse(prefs(c).getString("status", null))
    private fun save(c: Context, s: SystemStatus) { prefs(c).edit().putString("status", s.toJson().toString()).apply() }

    fun supported(c: Context): Boolean = c.checkSelfPermission("android.permission.ACCESS_CACHE_FILESYSTEM") == PackageManager.PERMISSION_GRANTED && File(DIR).isDirectory

    fun info(): SystemInfo = SystemInfo(Build.TIME / 1000, Build.VERSION.SECURITY_PATCH, Build.DEVICE,
        Build.getFingerprintedPartitions().firstOrNull { it.name == "vendor" }?.fingerprint ?: "")

    /** For the sync state; null on a phone that cannot update its system. */
    fun report(c: Context): JSONObject? {
        if (!supported(c)) return null
        val i = info()
        return JSONObject().put("build", i.build).put("securityPatch", i.securityPatch).put("device", i.device).put("vendor", i.vendor)
            .put("status", status(c)?.toJson() ?: JSONObject.NULL)
    }

    /**
     * Called with every look at the companion's jobs. [command] is the system update job if one is queued. [record] tells the companion it is
     * finished; [changed] that there is something new to report.
     */
    fun tick(c: Context, command: String?, finished: (String) -> Boolean, record: (String, String, String) -> Unit, changed: () -> Unit) {
        val app = c.applicationContext
        if (!supported(app)) return
        watchScreen(app)
        val st = status(app)
        if (st?.state == SystemStatus.RESTART) {
            if (SystemClock.elapsedRealtime() < System.currentTimeMillis() - st.at) { // the phone has been restarted since
                val end = SystemUpdate.afterRestart(st, info().build, System.currentTimeMillis())
                save(app, end); record(end.id, if (end.state == SystemStatus.DONE) "done" else "failed", end.detail); changed()
            } else restartIfIdle(app)
            return
        }
        val job = command?.let { SystemJob.parse(it) }
        if (job == null || finished(job.id)) {
            if (job == null && !working.get() && st != null && st.state != SystemStatus.DONE && st.state != SystemStatus.FAILED) { File(FILE).delete(); prefs(app).edit().remove("status").apply() }
            return
        }
        if (!working.compareAndSet(false, true)) return
        Thread {
            val wake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneguard:sysupdate")
            try { wake.acquire(60 * 60_000L); run(app, job, record, changed) }
            catch (e: Throwable) { fail(app, job, "stopped: ${e.javaClass.simpleName}", record, changed) }
            finally { if (wake.isHeld) wake.release(); working.set(false) }
        }.start()
    }

    private fun fail(c: Context, job: SystemJob, why: String, record: (String, String, String) -> Unit, changed: () -> Unit) {
        Log.log(c, "system update ${job.id}: $why")
        File(FILE).delete()
        save(c, SystemStatus(job.id, job.build, SystemStatus.FAILED, -1, why, System.currentTimeMillis()))
        record(job.id, "failed", why); changed()
    }

    private fun run(c: Context, job: SystemJob, record: (String, String, String) -> Unit, changed: () -> Unit) {
        SystemUpdate.refusal(job, info())?.let { fail(c, job, it, record, changed); return }
        fun note(state: String, pct: Int = -1, detail: String = "") { save(c, SystemStatus(job.id, job.build, state, pct, detail, System.currentTimeMillis())); changed() }
        val file = File(FILE)
        if (file.length() > job.size) file.delete()
        whyWait(c, job.size - file.length())?.let { note(SystemStatus.WAITING, detail = it); return }
        if (file.length() < job.size) {
            note(SystemStatus.DOWNLOADING, (file.length() * 100 / job.size).toInt())
            if (!download(job, file) { note(SystemStatus.DOWNLOADING, it) }) { note(SystemStatus.WAITING, detail = "download interrupted, will carry on"); return }
        }
        if (!sha256(file).equals(job.sha256, ignoreCase = true)) { fail(c, job, "the download is damaged (checksum)", record, changed); return }
        file.setReadable(true, false)
        install(c, job, ::note, record, changed)
    }

    private fun whyWait(c: Context, stillToFetch: Long): String? {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val wifi = cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val bat = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = (bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100) * 100 / (bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100)
        val charging = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) > 0
        return SystemUpdate.whyWait(wifi, level, charging, StatFs(DIR).availableBytes, stillToFetch)
    }

    /** Carries on where an earlier try stopped. False: not complete yet (try again later). */
    private fun download(job: SystemJob, file: File, progress: (Int) -> Unit): Boolean = try {
        val have = file.length()
        val h = URL(job.url).openConnection() as HttpURLConnection
        h.connectTimeout = 20_000; h.readTimeout = 60_000; h.instanceFollowRedirects = true
        if (have > 0) h.setRequestProperty("Range", "bytes=$have-")
        val code = h.responseCode
        if (code != 200 && code != 206) false else {
            var total = if (code == 206) have else 0L
            var shown = total * 100 / job.size
            h.inputStream.use { ins -> FileOutputStream(file, code == 206).use { os ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    total += n; if (total > job.size) break
                    os.write(buf, 0, n)
                    val pct = total * 100 / job.size
                    if (pct >= shown + 10) { shown = pct; progress(pct.toInt()) }
                }
            } }
            file.length() == job.size
        }
    } catch (_: Exception) { false }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins -> val buf = ByteArray(256 * 1024); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // android.os.UpdateEngine statuses and results that matter here
    private const val DOWNLOADING = 3; private const val VERIFYING = 4; private const val FINALIZING = 5; private const val NEED_REBOOT = 6
    private const val SUCCESS = 0; private const val UPDATED_BUT_NOT_ACTIVE = 52

    private fun install(c: Context, job: SystemJob, note: (String, Int, String) -> Unit, record: (String, String, String) -> Unit, changed: () -> Unit) {
        val end = CountDownLatch(1)
        var needsRestart = false
        var error = -1
        var shown = -10
        val engine = UpdateEngine()
        engine.bind(object : UpdateEngineCallback() {
            override fun onStatusUpdate(status: Int, percent: Float) {
                if (status == NEED_REBOOT) { needsRestart = true; end.countDown() }
                else if (status == DOWNLOADING || status == VERIFYING || status == FINALIZING) {
                    val pct = (percent * 100).toInt()
                    if (pct >= shown + 10 || pct < shown) { shown = pct; note(SystemStatus.INSTALLING, pct, "") }
                }
            }
            override fun onPayloadApplicationComplete(errorCode: Int) { error = errorCode; if (errorCode == SUCCESS) needsRestart = true; end.countDown() }
        })
        note(SystemStatus.INSTALLING, 0, "")
        try {
            // an install already running or waiting for its restart (this app was restarted meanwhile) refuses a second one: just follow it
            try { engine.applyPayload("file://$FILE", job.payloadOffset, job.payloadSize, job.headers.toTypedArray()) }
            catch (e: Exception) { Log.log(c, "update_engine: ${e.message}"); if (!end.await(60, TimeUnit.SECONDS) && shown < 0) { fail(c, job, "Android refused the update", record, changed); return } }
            end.await(60, TimeUnit.MINUTES)
        } finally { try { engine.unbind() } catch (_: Exception) { } }
        when {
            needsRestart -> { File(FILE).delete(); note(SystemStatus.RESTART, -1, ""); Log.log(c, "system update ${job.id}: installed, restarting when idle") }
            error != -1 && error != UPDATED_BUT_NOT_ACTIVE -> fail(c, job, "Android could not install it (code $error)", record, changed)
            else -> note(SystemStatus.WAITING, -1, "still installing")
        }
    }

    private var watching = false
    private fun watchScreen(c: Context) {
        if (watching) return
        watching = true
        if (!c.getSystemService(PowerManager::class.java).isInteractive) screenOffSince = SystemClock.elapsedRealtime()
        c.registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(x: Context, i: Intent) { screenOffSince = if (i.action == Intent.ACTION_SCREEN_OFF) SystemClock.elapsedRealtime() else 0L }
        }, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) })
    }

    private fun restartIfIdle(c: Context) {
        val power = c.getSystemService(PowerManager::class.java)
        val inCall = try { c.getSystemService(TelecomManager::class.java).isInCall } catch (_: SecurityException) { true }
        val offFor = if (screenOffSince == 0L) 0L else SystemClock.elapsedRealtime() - screenOffSince
        if (SystemUpdate.idleEnough(power.isInteractive, inCall, offFor)) { Log.log(c, "system update: restarting now"); power.reboot(null) }
    }
}
