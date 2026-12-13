package io.github.durkimat.phoneguard

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.durkimat.phoneguard.core.Engine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The single place that turns (config, boost, time) into a phone state. Call evaluate() on any trigger. */
object Controller {
    const val CH_STATUS = "status"
    const val CH_WARN = "warnings"
    const val NOTE_STATUS = 1
    const val NOTE_WARN = 2

    private val HM = SimpleDateFormat("EEE HH:mm", Locale.UK)

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "pg-evaluate") }
    private val queued = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Evaluate off the calling thread. An evaluation makes dozens of device-policy calls that wait on the system, which on this phone can take
     * longer than the 5 s Android allows the main thread (the "Phone Guard isn't responding" box after a boot or an update). Everything that
     * runs on the main thread must use this; [done] runs when the evaluation has finished (for a receiver to call finish()). A request made
     * while another is still waiting to start is folded into it.
     */
    fun evaluateAsync(c: Context, reason: String, done: (() -> Unit)? = null) {
        val app = c.applicationContext
        if (!queued.compareAndSet(false, true)) { done?.invoke(); return }
        worker.execute { queued.set(false); try { evaluate(app, reason) } finally { done?.invoke() } }
    }

    fun evaluate(c: Context, reason: String) {
        val asked = System.nanoTime()
        synchronized(this) {
            val waited = (System.nanoTime() - asked) / 1_000_000
            if (waited > 500) Log.log(c.applicationContext, "EVAL $reason waited ${waited}ms for another evaluation")
            evaluateNow(c, reason)
        }
    }

    private fun evaluateNow(c: Context, reason: String) {
        val app = c.applicationContext
        val t0 = System.nanoTime(); var last = t0; val laps = StringBuilder()
        fun lap(what: String) { val n = System.nanoTime(); if (n - last > 150_000_000L) laps.append(" $what=${(n - last) / 1_000_000}ms"); last = n }
        if (!Edition.enforcing(app)) {
            evaluateOpen(app, reason); return
        }
        Enforcer.grantOwnPermissions(app); lap("grant")
        Enforcer.ensureSideButton(app); Enforcer.ensureNoteListener(app); lap("services")
        PowerLog.sample(app, "eval"); lap("power")
        val now = Clock.now()
        val cfg = Store.config(app)
        var boost = Store.boost(app)
        if (boost != null && now >= boost.until) { Store.setBoost(app, null); boost = null }

        val eff = Engine.effective(cfg, boost, now)
        // a mode that no longer allows music stops what is playing (the radio, the app's music, Spotify elsewhere); where music stays allowed nothing stops
        try {
            val sp = app.createDeviceProtectedStorageContext().getSharedPreferences("music", Context.MODE_PRIVATE)
            val allowed = !eff.lockdown.kiosk
            if (sp.getBoolean("allowed", true) && !allowed) io.github.durkimat.phoneguard.music.MusicStop.all(app, "mode")
            else if (io.github.durkimat.phoneguard.music.LocalMusic.active && (eff.localMusic == "off" || (eff.homeMusic == "off" && io.github.durkimat.phoneguard.music.LocalMusic.streaming))) io.github.durkimat.phoneguard.music.MusicStop.local(app)
            if (!allowed || eff.localMusic == "off" || eff.homeMusic == "off") io.github.durkimat.phoneguard.music.HomeLibrary.stopCopy()
            if (sp.getBoolean("allowed", true) != allowed) sp.edit().putBoolean("allowed", allowed).apply()
        } catch (_: Exception) { }
        val res = Enforcer.applyApps(app, cfg, eff.allowed, hideStockHome = false) // not hidden: Android binds its recents and gesture service inside the stock launcher at every start, and hiding it made that crash at boot
        lap("apps")
        Enforcer.applyRestrictions(app, cfg); lap("restrict")
        io.github.durkimat.phoneguard.whatsapp.SetupRunner.syncQuiet(app)
        try { UpdateRunner.schedule(app) } catch (e: Exception) { Log.log(app, "updates: schedule ${e.javaClass.simpleName}") }
        Enforcer.protectProcesses(app); lap("protect")
        Enforcer.setGray(app, eff.gray); lap("gray")
        NoPopups.baseline(app); LockdownEnforcer.apply(app, eff.lockdown, Enforcer.launcherPackages(app)); lap("lockdown")
        // "Where to?" needs the phone's location switched on to find the way, but does not change what is reported to the parent (the mode's Location setting does)
        val locationOn = eff.location != "off" || Engine.whereTo(cfg, now) || Tracker.active(app)
        LocationLock.set(app, off = !locationOn); if (locationOn) LocationLock.require(app); lap("loclock")
        LocationReporter.apply(app, eff.location, eff.locEvery); lap("locrep")
        SyncClock.apply(app, eff)
        Tracker.reconcile(app); lap("track") // "Track now" carries on after a restart, and ends on time
        // notifications: on or off for this mode, and the apps HA hides; run the current ones through the rules again when that changed
        val hide = cfg?.notesHide ?: emptySet()
        if (io.github.durkimat.phoneguard.notes.Notes.enabled != (eff.notes == "show") || io.github.durkimat.phoneguard.notes.Notes.extraHidden != hide) {
            io.github.durkimat.phoneguard.notes.Notes.enabled = eff.notes == "show"; io.github.durkimat.phoneguard.notes.Notes.extraHidden = hide
            io.github.durkimat.phoneguard.notes.NoteService.instance?.reapply()
        }
        val soundNote = SoundEnforcer.apply(app, eff.sound); lap("sound")
        try { io.github.durkimat.phoneguard.whatsapp.WhatsApp.apply(app, cfg, eff) } catch (e: Throwable) { Log.log(app, "whatsapp apply failed: ${e.javaClass.simpleName}") }
        lap("whatsapp")

        // Warning before a change that removes apps, and the next alarm.
        val change = Engine.nextChange(cfg, boost, now)
        val warn = Engine.warningFor(cfg, boost, now, res.manageable)
        var alarmAt = now + 30 * 60_000L // safety re-check at least every 30 minutes
        if (change != null) alarmAt = minOf(alarmAt, change.first)
        var warnNote = ""
        if (warn != null) {
            val warnTime = warn.first - Engine.WARN_MS
            if (Store.lastWarned(app) != warn.first) {
                if (now >= warnTime) {
                    Notifier.warn(app, "Phone changes to ${Engine.modeDef(cfg, warn.second.modeId).name} at ${HM.format(Date(warn.first)).takeLast(5)}",
                        "Some apps will close. Save what you are doing.")
                    Store.setLastWarned(app, warn.first)
                    warnNote = " WARNED"
                } else {
                    alarmAt = minOf(alarmAt, warnTime)
                }
            }
        }
        arm(app, alarmAt)
        io.github.durkimat.phoneguard.net.RadioManager.evaluate(app, "config")

        val modeName = (if (eff.modeId == Engine.SETUP) "WhatsApp setup" else Engine.modeDef(cfg, eff.modeId).name) + (if (boost != null) " + boost" else "")
        val until = change?.let { HM.format(Date(it.first)) } ?: "no change planned"
        val line = "$modeName until $until"
        Store.summary(app, line)
        Notifier.status(app, line)
        Log.log(app, "EVAL $reason: mode=${eff.modeId}${if (boost != null) "+boost(${boost.mode})" else ""} all=${eff.allowed.all} " +
            "allow=${eff.allowed.pkgs.size} gray=${eff.gray} sound=$soundNote wa=${eff.wa} inbound=${if (eff.inbound) "allowed" else "BLOCKED"} hid=${res.hid} unhid=${res.unhid} failed=${res.failed} " +
            "lock=${eff.lockdown.launcher}/touch${if (eff.lockdown.touch) "On" else "Off"}/shade${if (eff.lockdown.shade) "On" else "Off"}/kiosk${if (eff.lockdown.kiosk) "On" else "Off"} " +
            "ours=${Store.hidden(app).size} next=${change?.first?.let { Date(it) }} alarm=${Date(alarmAt)}$warnNote")
    }

    /**
     * Everything that is not enforcement, for a phone that is not an enforcing Family phone (first boot, Open, or a Family phone whose owner rights are
     * gone): no hiding, no restrictions, no lockdown, no reporting. Each step is optional and must never need a device owner.
     */
    private fun evaluateOpen(app: Context, reason: String) {
        val ed = Edition.get(app)
        val why = if (ed == EditionState.FAMILY) "not device owner, nothing enforced" else "${ed.name.lowercase()} phone, nothing enforced"
        try { Enforcer.ensureSideButton(app); Enforcer.ensureNoteListener(app) } catch (e: Exception) { Log.log(app, "open services: ${e.javaClass.simpleName}") }
        try { // the options an Open phone chose (sound, notifications, WhatsApp checks) take effect here, with no device owner
            val eff = Engine.effective(Store.config(app), null, Clock.now())
            val hide = Store.config(app)?.notesHide ?: emptySet()
            if (io.github.durkimat.phoneguard.notes.Notes.enabled != (eff.notes == "show") || io.github.durkimat.phoneguard.notes.Notes.extraHidden != hide) {
                io.github.durkimat.phoneguard.notes.Notes.enabled = eff.notes == "show"; io.github.durkimat.phoneguard.notes.Notes.extraHidden = hide
                io.github.durkimat.phoneguard.notes.NoteService.instance?.reapply()
            }
            SoundEnforcer.apply(app, eff.sound)
            io.github.durkimat.phoneguard.whatsapp.WhatsApp.apply(app, Store.config(app), eff)
            SyncClock.apply(app, eff) // an Open phone checks its calendars and email on the same timer
        } catch (e: Throwable) { Log.log(app, "open options: ${e.javaClass.simpleName}") }
        try { NoPopups.baseline(app) } catch (e: Exception) { Log.log(app, "open no-popups: ${e.javaClass.simpleName}") }
        try { io.github.durkimat.phoneguard.net.RadioManager.evaluate(app, "config") } catch (e: Exception) { Log.log(app, "open radio: ${e.javaClass.simpleName}") }
        Log.log(app, "EVAL $reason: $why")
        val line = when (ed) { EditionState.FAMILY -> "Not device owner"; EditionState.OPEN -> "Open phone"; EditionState.FIRST_BOOT -> "Not set up yet" }
        Store.summary(app, line)
        Notifier.status(app, if (ed == EditionState.FAMILY) "Not set up as device owner" else line)
    }

    private fun arm(c: Context, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            c, 1, Intent(c, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val real = System.currentTimeMillis() + Clock.untilReal(at)
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, real, pi)
        else { Log.log(c, "exact alarms not permitted, using inexact"); am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, real, pi) }
    }
}

object Notifier {
    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) {
        nm(c).createNotificationChannel(NotificationChannel(Controller.CH_STATUS, "Phone Guard status", NotificationManager.IMPORTANCE_LOW))
        nm(c).createNotificationChannel(NotificationChannel(Controller.CH_WARN, "Phone Guard warnings", NotificationManager.IMPORTANCE_HIGH))
    }

    fun build(c: Context, text: String): android.app.Notification {
        channels(c)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return android.app.Notification.Builder(c, Controller.CH_STATUS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Phone Guard")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    fun status(c: Context, text: String) {
        try { nm(c).notify(Controller.NOTE_STATUS, build(c, text)) } catch (_: Exception) { }
    }

    fun warn(c: Context, title: String, text: String) {
        channels(c)
        val n = android.app.Notification.Builder(c, Controller.CH_WARN)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).build()
        try { nm(c).notify(Controller.NOTE_WARN, n) } catch (_: Exception) { }
    }
}
