package io.github.durkimat.phoneguard.companion

import android.app.KeyguardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.core.CheckPlan

/**
 * While the phone is unlocked and in use, asks the companion about once a minute whether a parent has changed anything, and checks in
 * fully only when they have. A plain timer with no alarm and no wake lock: it cannot keep the phone or its radios awake.
 */
object FastCheck {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var failures = 0
    @Volatile private var askedAt = 0L
    @Volatile private var busy = false
    private var context: Context? = null

    private val tick = Runnable { run() }

    /** The phone may have come into use (unlocked, or the screen on with no lock): start asking, soon. */
    fun start(c: Context) {
        val app = c.applicationContext
        main.post {
            context = app
            main.removeCallbacks(tick)
            if (inUse(app)) { failures = 0; main.postDelayed(tick, CheckPlan.firstDelayMs(if (askedAt == 0L) -1 else SystemClock.elapsedRealtime() - askedAt)) }
        }
    }

    fun stop() { main.post { main.removeCallbacks(tick) } }

    private fun inUse(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java).isInteractive && !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun online(c: Context): Boolean = try {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    } catch (_: Exception) { false }

    private fun run() {
        val c = context ?: return
        if (!inUse(c)) return // unlocking starts it again
        if (!busy && online(c) && CheckPlan.wanted(true, WorkerLink.isPaired(c), WorkerLink.knownRev(c) >= 0)) {
            busy = true; askedAt = SystemClock.elapsedRealtime()
            WorkerLink.async {
                try {
                    if (WorkerLink.anythingNew(c)) { val r = WorkerLink.sync(c, "changes"); if (r.startsWith("failed")) failures++ else failures = 0 }
                    else failures = 0
                } catch (e: Exception) {
                    if (failures == 0) Log.log(c, "quick check failed: ${e.javaClass.simpleName}: ${e.message}")
                    failures++
                } finally { busy = false }
            }
        }
        main.postDelayed(tick, CheckPlan.nextDelayMs(failures))
    }
}
