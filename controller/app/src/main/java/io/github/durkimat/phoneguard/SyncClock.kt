package io.github.durkimat.phoneguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import io.github.durkimat.phoneguard.calendar.Subscriptions
import io.github.durkimat.phoneguard.companion.WorkerLink
import io.github.durkimat.phoneguard.core.Effective
import io.github.durkimat.phoneguard.core.Engine
import io.github.durkimat.phoneguard.core.SyncPlan
import io.github.durkimat.phoneguard.mail.Mail
import io.github.durkimat.phoneguard.net.RadioManager
import io.github.durkimat.phoneguard.whatsapp.WhatsApp

/**
 * The one timer behind every regular use of data (see [SyncPlan]): check-in, position, calendar, email and WhatsApp. "Track now",
 * ringing, messages and calls do not wait for it.
 */
object SyncClock {
    private const val AWAKE_MS = 3 * 60_000L

    private fun sp(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("syncclock", Context.MODE_PRIVATE)
    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 41, Intent(c, AlarmReceiver::class.java).putExtra("kind", "tick"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun current(c: Context) = Engine.effective(Store.config(c), Store.boost(c), Clock.now())
    private fun cycle(eff: Effective) = SyncPlan.cycle(eff.sync, eff.location, eff.locEvery)

    private fun set(c: Context, at: Long, cycleMin: Int) {
        sp(c).edit().putLong("due", at).putInt("cycle", cycleMin).apply()
        val am = c.getSystemService(AlarmManager::class.java)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c)) }
        catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c)) }
    }

    /** Called at every look at the mode (and so after a restart or update): keeps the timer set, and catches up a tick that was missed. */
    fun apply(c: Context, eff: Effective) {
        val now = System.currentTimeMillis(); val every = cycle(eff); val s = sp(c)
        val due = s.getLong("due", 0L)
        val missed = due in 1..now
        val keep = s.getInt("cycle", 0) == every && due > now && due <= SyncPlan.nextSlot(now, every)
        if (s.getInt("cycle", 0) != every) Log.log(c, "sync: every $every min")
        // set again even when kept: a restart clears timers, and setting the same time twice changes nothing
        set(c, if (missed) now + 5_000 else if (keep) due else SyncPlan.nextSlot(now, every), every)
    }

    fun onAlarm(c: Context, pending: BroadcastReceiver.PendingResult?) {
        val app = c.applicationContext
        val eff = current(app); val every = cycle(eff); val now = System.currentTimeMillis()
        set(app, SyncPlan.nextSlot(now + 30_000, every), every) // first, so nothing that goes wrong here ends the chain

        fun take(job: String, minutes: Int): Boolean {
            if (!SyncPlan.due(sp(app).getLong("last_$job", 0L), minutes, every, now)) return false
            sp(app).edit().putLong("last_$job", now).apply(); return true
        }
        val loc = eff.location != "off" && !eff.sync.locManual && take("loc", eff.locEvery)
        val cal = take("cal", SyncPlan.cal(eff.sync))
        val mail = take("mail", SyncPlan.mail(eff.sync))
        val wa = take("wa", SyncPlan.wa(eff.sync, eff.wa))
        Log.log(app, "sync: tick" + listOfNotNull("location".takeIf { loc }, "calendar".takeIf { cal }, "email".takeIf { mail }, "whatsapp".takeIf { wa }).joinToString("") { ", $it" })

        // a position report ends with a check-in of its own, so only one of the two starts here
        if (loc) LocationReporter.onAlarm(app, null) else if (WorkerLink.isPaired(app)) WorkerLink.runAsync(app, "poll")
        run(app, pending, cal, mail, wa)
    }

    /** "Check now" on the phone: everything that is not switched off, whatever its turn. The check-in itself is the caller's. */
    fun runAll(c: Context) {
        val app = c.applicationContext
        val eff = current(app)
        run(app, null, SyncPlan.cal(eff.sync) >= 0, SyncPlan.mail(eff.sync) >= 0, SyncPlan.wa(eff.sync, eff.wa) >= 0)
    }

    private fun run(app: Context, pending: BroadcastReceiver.PendingResult?, cal: Boolean, mail: Boolean, wa: Boolean) {
        if (!cal && !mail && !wa) { pending?.finish(); return }
        val awake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phoneguard:sync").apply { setReferenceCounted(false); acquire(AWAKE_MS) }
        RadioManager.begin(app, "sync")
        pending?.finish()
        Thread {
            try {
                RadioManager.awaitNetwork(app, 20_000)
                if (cal) try { Subscriptions.refresh(app, force = true) } catch (e: Exception) { Log.log(app, "sync: calendar ${e.javaClass.simpleName}") }
                if (mail) try { if (Mail.account(app) != null) Mail.sync(app) } catch (e: Exception) { Log.log(app, "sync: email ${e.javaClass.simpleName}") }
                if (wa) try { WhatsApp.poll(app) } catch (e: Throwable) { Log.log(app, "sync: whatsapp ${e.javaClass.simpleName}") }
            } finally {
                RadioManager.end(app, "sync")
                if (awake.isHeld) awake.release()
            }
        }.start()
    }
}
