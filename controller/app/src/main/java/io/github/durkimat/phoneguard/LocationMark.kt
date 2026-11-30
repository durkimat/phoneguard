package io.github.durkimat.phoneguard

import android.os.Handler
import android.os.Looper

/**
 * Whether the top bar shows the location symbol because the position is being followed continuously: a parent's "Track now", or Live reports.
 * (The bar also shows it while Navigate is on screen, which the screens know for themselves.) The ordinary timed reports do not show it.
 */
object LocationMark {
    @Volatile var tracking = false
        set(value) { if (field != value) { field = value; fire() } }
    @Volatile var live = false
        set(value) { if (field != value) { field = value; fire() } }
    val on: Boolean get() = tracking || live

    private val listeners = ArrayList<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    fun onChange(l: () -> Unit) { synchronized(listeners) { listeners.add(l) } }
    fun offChange(l: () -> Unit) { synchronized(listeners) { listeners.remove(l) } }
    private fun fire() { val ls = synchronized(listeners) { ArrayList(listeners) }; if (ls.isNotEmpty()) main.post { ls.forEach { it() } } }
}
