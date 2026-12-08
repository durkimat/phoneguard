package io.github.durkimat.phoneguard

import io.github.durkimat.phoneguard.update.Phase
import io.github.durkimat.phoneguard.update.SelfInstall
import io.github.durkimat.phoneguard.update.UpdateStatus
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import io.github.durkimat.phoneguard.core.AppCmd
import io.github.durkimat.phoneguard.core.LiveRules
import io.github.durkimat.phoneguard.live.LiveCommands
import io.github.durkimat.phoneguard.core.ImageApps
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Two jobs for a parent, sent in the settings from HA: updating Phone Guard itself ("Update this phone") and removing an app the parent does
 * not want ("Remove" on the app's row). As device owner it does both silently. It waits for Wi-Fi, enough battery and storage; downloads over https; checks the SHA-256 HA sent; and installs through the
 * package installer (Android itself refuses an update signed by a different key). It also updates the few apps that come inside the phone's image ([ImageApps]). Each job is done once and its result goes back to
 * the parent: the phone checks in as soon as there is one, and as soon as an update of itself changes stage ([UpdateStatus]). The one other app it installs is the Aurora Store, pinned by address and checksum in [StoreApp] (owner decision 2026-11-15); any other app is refused, and people install their own apps with Aurora while HA only decides who sees them.
 * Protected apps (phone, messages, settings, Home Assistant and Phone Guard itself) can never be removed.
 */
object AppInstaller {
    private const val MAX_BYTES = 400L * 1024 * 1024
    private const val ACTION = "io.github.durkimat.phoneguard.INSTALL_RESULT"
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    class Result(val status: Int, val message: String)
    private val waiting = ConcurrentHashMap<String, CountDownLatch>()
    private val results = ConcurrentHashMap<String, Result>()

    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("installer", Context.MODE_PRIVATE)
    private fun file(c: Context) = File(c.createDeviceProtectedStorageContext().filesDir, "installs.log")

    /** The finished jobs: [id, "done" or "failed", detail, time ms]; kept until HA has them. */
    @Synchronized
    internal fun record(c: Context, id: String, status: String, detail: String) {
        progress.remove(id)
        try {
            prefs(c).edit().putString("r_$id", status).apply()
            file(c).appendText(JSONArray().put(id).put(status).put(detail.take(120)).put(System.currentTimeMillis()).toString() + "\n")
            Log.log(c, "app job $id: $status ${detail.take(80)}")
        } catch (_: Exception) { }
        val s = status(c)
        if (s?.job == id) {
            val done = status == "done"
            save(c, s.copy(phase = if (done) Phase.DONE else Phase.FAILED, detail = detail.take(120), percent = -1, at = System.currentTimeMillis()))
            if (!done) announce(c, "Update failed. See Settings, This phone, About phone")
        }
        report(c) // now, not at the next check-in: otherwise the parent's page goes on saying "waiting"
    }

    // ---- where each job has got to, for the parent's page: id -> [id, "waiting" | "downloading" | "installing", detail, percent or -1]
    private val progress = ConcurrentHashMap<String, JSONArray>()

    fun jobProgress(): JSONArray = JSONArray().also { all -> progress.values.take(10).forEach(all::put) }

    /** Notes it; checks in only when the stage or the reason changes, not for each percent or point of battery. */
    private fun working(c: Context, id: String, state: String, detail: String = "", percent: Int = -1) {
        val was = progress.put(id, JSONArray().put(id).put(state).put(detail.take(120)).put(percent))
        fun key(stage: String, why: String) = stage + why.replace(Regex("[0-9]+"), "#")
        if (was == null || key(was.optString(1), was.optString(2)) != key(state, detail.take(120))) report(c)
    }

    // ---- the update of Phone Guard itself: where it has got to

    fun status(c: Context): UpdateStatus? = prefs(c).getString("status", null)?.let { try { UpdateStatus.fromJson(JSONObject(it)) } catch (_: Exception) { null } }

    private fun save(c: Context, s: UpdateStatus?) {
        prefs(c).edit().apply { if (s == null) remove("status") else putString("status", s.toJson().toString()) }.apply()
    }

    /** Keeps the new stage, and checks in when there is something new for the parent to see (see [UpdateStatus.reportKey]). */
    private fun moveTo(c: Context, s: UpdateStatus) {
        save(c, s)
        if (prefs(c).getString("reported", null) != s.reportKey) {
            prefs(c).edit().putString("reported", s.reportKey).apply()
            Log.log(c, "update: ${s.words}")
            report(c)
        }
    }

    /** Asks for a check-in, which carries the results and the status. */
    private fun report(c: Context) {
        val app = c.applicationContext
        if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(app)) io.github.durkimat.phoneguard.companion.WorkerLink.runAsync(app, "update status")
        else if (Link.isPaired(app)) Link.runAsync(app, "update status")
    }

    /** A line for the home screen about an update, shown once; it needs nothing pressed. */
    private fun announce(c: Context, text: String) {
        prefs(c).edit().putString("announce", text).apply()
        io.github.durkimat.phoneguard.launcher.LauncherActivity.showAnnouncement()
    }

    /** The notice waiting to be read. It stays until [announcementRead]: a screen that is rebuilt or asleep must not swallow it. */
    fun announcement(c: Context): String? = prefs(c).getString("announce", null)
    fun announcementRead(c: Context, text: String) { if (announcement(c) == text) prefs(c).edit().remove("announce").apply() }

    private fun selfInstall(c: Context): SelfInstall? = prefs(c).getString("self", null)?.let { try { SelfInstall.fromJson(JSONObject(it)) } catch (_: Exception) { null } }
    private fun forgetSelfInstall(c: Context) { prefs(c).edit().remove("self").commit() }
    private fun ownPackage(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0)

    /** Looks at what is installed to see whether an update handed to Android has happened. Cheap when none has. */
    @Synchronized
    fun confirmSelfInstall(c: Context) {
        val s = selfInstall(c) ?: return
        val now = try { ownPackage(c) } catch (_: Exception) { return }
        when (s.outcome(now.longVersionCode, now.lastUpdateTime, System.currentTimeMillis())) {
            SelfInstall.Outcome.INSTALLED -> {
                forgetSelfInstall(c)
                val asked = if (s.version.isNotEmpty() && s.version != now.versionName) " (asked for ${s.version})" else ""
                record(c, s.job, "done", "now running ${now.versionName}$asked")
            }
            SelfInstall.Outcome.NOT_INSTALLED -> { forgetSelfInstall(c); record(c, s.job, "failed", "Android did not install it") }
            SelfInstall.Outcome.STILL_GOING -> { }
        }
    }

    /** The app has just been replaced, by whatever route: confirm the job if there was one, and say which version is now running. */
    fun afterReplaced(c: Context) {
        confirmSelfInstall(c)
        announce(c, "Phone Guard updated to ${io.github.durkimat.phoneguard.BuildConfig.VERSION_NAME}")
    }

    @Synchronized
    fun pending(c: Context): JSONArray {
        confirmSelfInstall(c) // so a check-in after an update carries its result
        val out = JSONArray()
        try {
            val p = prefs(c); val since = p.getLong("uploaded", 0); var last = since
            file(c).takeIf { it.exists() }?.forEachLine { l ->
                try { val a = JSONArray(l); val t = a.getLong(3); if (t > since && out.length() < 50) { out.put(a); last = maxOf(last, t) } } catch (_: Exception) { }
            }
            p.edit().putLong("inflight", last).apply()
        } catch (_: Exception) { }
        return out
    }

    fun commit(c: Context) { val p = prefs(c); p.edit().putLong("uploaded", p.getLong("inflight", p.getLong("uploaded", 0))).apply() }

    /** Start the jobs on their own thread (one at a time); called after each settings update. */
    fun processSoon(c: Context) {
        val app = c.applicationContext
        val jobs = Store.config(app)?.appCommands.orEmpty()
        progress.keys.retainAll(jobs.map { it.id }.toSet()) // a job the parent has cancelled is not being worked on
        // an update that was waiting and is no longer asked for (the parent cancelled it) is not waiting any more
        status(app)?.let { s -> if ((s.phase == Phase.WAITING || s.phase == Phase.DOWNLOADING) && jobs.none { it.id == s.job } && !running.get()) save(app, null) }
        // find my phone and messages are handled at once, here, not behind the installer's Wi-Fi and battery rules (LiveCommands)
        LiveCommands.run(app, jobs, { id -> prefs(app).getString("r_$id", null) != null }, { id, s, d -> record(app, id, s, d) })
        // a system update takes a long time and ends after a restart, so it runs on its own (SystemUpdater)
        SystemUpdater.tick(app, jobs.firstOrNull { it.kind == "sysupdate" }?.extra, { id -> prefs(app).getString("r_$id", null) != null }, { id, s, d -> record(app, id, s, d) }, { report(app) })
        if (jobs.none { it.kind != "sysupdate" && !LiveRules.isLive(it.kind) } || !running.compareAndSet(false, true)) return
        Thread { try { process(app) } catch (e: Exception) { Log.log(app, "app jobs: ${e.javaClass.simpleName}") } finally { running.set(false) } }.start()
    }

    /** Debug builds only, for the emulator: runs one job as if the companion had sent it (there is none there to send it). */
    fun debugRun(c: Context, cmd: AppCmd) {
        if (!io.github.durkimat.phoneguard.BuildConfig.DEBUG || !running.compareAndSet(false, true)) return
        val app = c.applicationContext
        Thread { try { process(app, listOf(cmd), Store.config(app)) } catch (e: Exception) { Log.log(app, "app jobs: ${e.javaClass.simpleName}") } finally { running.set(false) } }.start()
    }

    private fun process(c: Context) {
        val cfg = Store.config(c) ?: return
        process(c, cfg.appCommands, cfg)
    }

    private fun process(c: Context, jobs: List<AppCmd>, cfg: io.github.durkimat.phoneguard.core.Config?) {
        val p = prefs(c)
        StoreInstall.cleanup(c)
        confirmSelfInstall(c)
        for (cmd in jobs) {
            if (cmd.id.isEmpty() || p.getString("r_${cmd.id}", null) != null) continue // done already
            if (cmd.kind == "sysupdate") continue // SystemUpdater
            if (LiveRules.isLive(cmd.kind)) continue // handled at once, in processSoon (LiveCommands)
            if (selfInstall(c)?.job == cmd.id) continue // handed to Android: waiting to see it
            val ownUpdate = cmd.kind == "update" && cmd.pkg == c.packageName
            val wait = whyWait(c, cmd) ?: if (cmd.kind == "storeinstall") StoreInstall.whyWait(c) else null
            if (wait != null) {
                Log.log(c, "app job ${cmd.id} waits: $wait")
                working(c, cmd.id, "waiting", UpdateStatus.waitingWords(wait))
                if (ownUpdate) moveTo(c, UpdateStatus(cmd.id, UpdateStatus.versionIn(cmd.name), Phase.WAITING, wait, at = System.currentTimeMillis()))
                continue
            }
            when {
                cmd.kind == "update" && cmd.pkg == c.packageName -> install(c, cmd)
                cmd.kind == "install" -> installStore(c, cmd)
                cmd.kind == "appupdate" -> updateImageApp(c, cmd)
                cmd.kind == "storeinstall" -> StoreInstall.run(c, cmd) { status, detail -> record(c, cmd.id, status, detail) }
                cmd.kind == "remove" && (cfg == null || cmd.pkg in Protected.all(c, cfg) || cmd.pkg == c.packageName) -> record(c, cmd.id, "failed", "protected app")
                cmd.kind == "remove" -> remove(c, cmd)
                else -> record(c, cmd.id, "failed", "not a job this phone does")
            }
        }
    }

    /** Why a job should wait for later (null when it can go now). */
    private fun whyWait(c: Context, cmd: AppCmd): String? {
        if (cmd.kind == "remove") return null
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
        if (cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) != true) return "no Wi-Fi"
        val bat = c.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = (bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100) * 100 / (bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100)
        val charging = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) > 0
        if (level < 25 && !charging) return "battery $level%"
        val free = StatFs(c.cacheDir.path).availableBytes
        if (cmd.size > 0 && free < cmd.size * 2 + 50L * 1024 * 1024) return "storage"
        return null
    }

    private fun download(c: Context, cmd: AppCmd, progress: (Int) -> Unit = {}): File? {
        if (!cmd.url.startsWith("https://")) { record(c, cmd.id, "failed", "address is not https"); return null }
        val dir = File(c.cacheDir, "apks").apply { mkdirs() }
        val out = File(dir, "${cmd.id}.apk")
        try {
            val h = URL(cmd.url).openConnection() as HttpURLConnection
            h.connectTimeout = 20_000; h.readTimeout = 60_000; h.instanceFollowRedirects = true
            if (h.responseCode != 200) { record(c, cmd.id, "failed", "download HTTP ${h.responseCode}"); return null }
            val md = MessageDigest.getInstance("SHA-256")
            var total = 0L
            h.inputStream.use { ins -> out.outputStream().use { os ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    total += n; if (total > MAX_BYTES) { record(c, cmd.id, "failed", "too large"); out.delete(); return null }
                    md.update(buf, 0, n); os.write(buf, 0, n)
                    if (cmd.size > 0) progress((total * 100 / cmd.size).toInt().coerceIn(0, 100))
                }
            } }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (!got.equals(cmd.sha256, ignoreCase = true)) { record(c, cmd.id, "failed", "checksum does not match"); out.delete(); return null }
            return out
        } catch (e: Exception) { record(c, cmd.id, "failed", "download: ${e.javaClass.simpleName}"); out.delete(); return null }
    }

    private fun sender(c: Context, id: String): android.content.IntentSender =
        PendingIntent.getBroadcast(c, id.hashCode(), Intent(c, InstallResultReceiver::class.java).setAction(ACTION).putExtra("job", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender

    /** A newer version of one of the image's own apps ([ImageApps]). The file is looked at before it is handed to Android. */
    private fun updateImageApp(c: Context, cmd: AppCmd) {
        ImageApps.refusal(cmd)?.let { record(c, cmd.id, "failed", it); return }
        val installed = ImageAppState.info(c, cmd.pkg)?.longVersionCode ?: run { record(c, cmd.id, "failed", "that app is not on this phone"); return }
        install(c, cmd) { apk ->
            val file = c.packageManager.getPackageArchiveInfo(apk.path, 0)
            ImageApps.fileRefusal(cmd, file?.packageName, file?.longVersionCode ?: 0L, installed)
        }
    }

    private fun install(c: Context, cmd: AppCmd, check: (File) -> String? = { null }) {
        val ownUpdate = cmd.pkg == c.packageName
        var following: UpdateStatus? = null
        if (ownUpdate) {
            following = UpdateStatus(cmd.id, UpdateStatus.versionIn(cmd.name), Phase.DOWNLOADING, percent = 0, at = System.currentTimeMillis())
            moveTo(c, following)
            announce(c, "Updating Phone Guard...")
        }
        var shown = 0
        working(c, cmd.id, "downloading", percent = 0)
        val apk = download(c, cmd) { pct -> if (pct >= shown + 5 || (pct == 100 && shown != 100)) { shown = pct; following?.let { save(c, it.copy(percent = pct)) }; working(c, cmd.id, "downloading", percent = pct) } } ?: return
        check(apk)?.let { record(c, cmd.id, "failed", it); apk.delete(); return }
        working(c, cmd.id, "installing")
        try {
            val pi = c.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(cmd.pkg)
            if (android.os.Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val sid = pi.createSession(params)
            val session = pi.openSession(sid)
            apk.inputStream().use { ins -> session.openWrite("app.apk", 0, apk.length()).use { os -> ins.copyTo(os); session.fsync(os) } }
            val latch = CountDownLatch(1); waiting[cmd.id] = latch
            if (ownUpdate) {
                // this process is replaced, so nothing is "done" yet: note what is installed now, and look again afterwards (confirmSelfInstall)
                val now = ownPackage(c)
                prefs(c).edit().putString("self", SelfInstall(cmd.id, UpdateStatus.versionIn(cmd.name), now.longVersionCode, now.lastUpdateTime, System.currentTimeMillis()).toJson().toString()).commit()
                following?.let { moveTo(c, it.copy(phase = Phase.INSTALLING, percent = -1)) }
            }
            session.commit(sender(c, cmd.id))
            session.close()
            if (ownUpdate) return
            if (!latch.await(180, TimeUnit.SECONDS)) { record(c, cmd.id, "failed", "no answer from Android"); return }
            val r = results.remove(cmd.id)
            if (r?.status == PackageInstaller.STATUS_SUCCESS) record(c, cmd.id, "done", "installed ${cmd.name}") else record(c, cmd.id, "failed", r?.message ?: "install failed")
        } catch (e: Exception) { if (ownUpdate) forgetSelfInstall(c); record(c, cmd.id, "failed", "install: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
        finally { waiting.remove(cmd.id); apk.delete() }
    }

    /** The one app this phone installs for a parent: Aurora Store, exactly as pinned in [StoreApp]. Anything else is refused. */
    private fun installStore(c: Context, cmd: AppCmd) {
        StoreApp.refusal(cmd)?.let { record(c, cmd.id, "failed", it); return }
        if ((StoreApp.versionCode(c) ?: 0L) >= StoreApp.VERSION_CODE) { StoreApp.ensureGrants(c); record(c, cmd.id, "done", "already installed"); return }
        val pinned = StoreApp.pinned(cmd)
        install(c, pinned)
        if (StoreApp.installed(c)) StoreApp.ensureGrants(c)
    }

    /** Remove step of "Remove WhatsApp" on the phone (SIM method): uninstalls the official app now, as a companion "remove" job would. Run off the main thread. */
    fun removeOfficialWhatsApp(c: Context) = remove(c, AppCmd("local-wa-remove-" + System.currentTimeMillis(), "remove", "com.whatsapp", "WhatsApp", "", "", 0))

    private fun remove(c: Context, cmd: AppCmd) {
        try {
            // an app we hid (a new one starts hidden) looks uninstalled to a plain lookup, so ask for uninstalled packages too and show it again first
            val ai = try { c.packageManager.getApplicationInfo(cmd.pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES) } catch (_: Exception) { null }
            if (ai == null || (ai.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED) == 0) { record(c, cmd.id, "done", "was not installed"); return }
            val dpm = Dpm.dpm(c); val admin = Dpm.admin(c)
            if (dpm.isApplicationHidden(admin, cmd.pkg)) dpm.setApplicationHidden(admin, cmd.pkg, false)
            Store.setHidden(c, Store.hidden(c) - cmd.pkg)
            val latch = CountDownLatch(1); waiting[cmd.id] = latch
            c.packageManager.packageInstaller.uninstall(cmd.pkg, sender(c, cmd.id))
            if (!latch.await(60, TimeUnit.SECONDS)) { record(c, cmd.id, "failed", "no answer from Android"); return }
            val r = results.remove(cmd.id)
            if (r?.status == PackageInstaller.STATUS_SUCCESS) record(c, cmd.id, "done", "removed ${cmd.name}") else record(c, cmd.id, "failed", r?.message ?: "remove failed")
        } catch (e: Exception) { record(c, cmd.id, "failed", "remove: ${e.javaClass.simpleName}") }
        finally { waiting.remove(cmd.id) }
    }

    /** Android's answer to a session commit or an uninstall. */
    class InstallResultReceiver : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val job = i.getStringExtra("job") ?: return
            val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
            if (selfInstall(c)?.job == job) { // Android's answer about our own update: only a refusal needs saying here
                if (status == PackageInstaller.STATUS_SUCCESS) confirmSelfInstall(c)
                else { forgetSelfInstall(c); record(c, job, "failed", if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) "Android wanted a confirmation" else "Android refused it: ${msg.take(80)}") }
                return
            }
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) { results[job] = Result(status, "Android wanted a confirmation"); waiting[job]?.countDown(); return }
            results[job] = Result(status, msg)
            waiting[job]?.countDown()
        }
    }
}
