package io.github.durkimat.phoneguard

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) { Log.log(context, "admin enabled") }
    override fun onDisabled(context: Context, intent: Intent) { Log.log(context, "admin disabled") }
}

/** Boot, app update and clock changes: re-evaluate and make sure the service is running. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Log.log(c, "trigger ${i.action?.substringAfterLast('.')}")
        GuardService.start(c)
        io.github.durkimat.phoneguard.alarm.AlarmStore.reschedule(c) // alarms and the timer survive a restart, an update and a clock or zone change
        val pending = goAsync() // the evaluation waits on the system for seconds: not on the main thread
        Controller.evaluateAsync(c, i.action?.substringAfterLast('.') ?: "boot") {
            try {
                if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    StoreInstall.cleanup(c) // a store job that a restart cut short left the store shown
                    StoreApp.ensureGrants(c) // the app store keeps what it needs to download and install, after every boot and update
                    if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) AppInstaller.afterReplaced(c) else AppInstaller.confirmSelfInstall(c)
                    Link.schedulePoll(c, 30_000) // soon after boot, once the network is up
                    io.github.durkimat.phoneguard.companion.WorkerLink.schedulePoll(c, 45_000)
                }
            } finally { pending.finish() }
        }
    }
}

/** The one exact alarm: fires at the next mode change, the 10-minute warning, or the safety re-check. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.getStringExtra("kind") == "sync") Link.runAsync(c, "poll", goAsync())
        else if (i.getStringExtra("kind") == "wsync") io.github.durkimat.phoneguard.companion.WorkerLink.runAsync(c, "poll", goAsync())
        else if (i.getStringExtra("kind") == "loc") LocationReporter.onAlarm(c, goAsync())
        else if (i.getStringExtra("kind") == "tick") SyncClock.onAlarm(c, goAsync())
        else if (i.getStringExtra("kind") == "follow") Tracker.ended(c)
        else if (i.getStringExtra("kind") == "sweep") {
            // only if the screen is still off when the timer fires
            val pending = goAsync()
            Thread { try { if (!c.getSystemService(android.os.PowerManager::class.java).isInteractive) IdleReaper.sweep(c) } finally { pending.finish() } }.start()
        }
        else if (i.getStringExtra("kind") == "radio") io.github.durkimat.phoneguard.net.RadioManager.evaluate(c, "alarm")
        else { val pending = goAsync(); Controller.evaluateAsync(c, "alarm") { pending.finish() } }
    }
}

/**
 * "Sync now". HA's Companion app broadcasts this when a parent changes something. It carries no data
 * and the sender is not verified, so all it can do is make us ask HA, which is signed. Rate limited.
 */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val now = System.currentTimeMillis()
        if (now - last < 5_000) return
        last = now
        Log.log(c, "nudge received")
        Link.runAsync(c, "nudge", goAsync())
    }

    companion object { @Volatile private var last = 0L }
}
