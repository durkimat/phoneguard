package io.github.durkimat.phoneguard.calm

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import io.github.durkimat.phoneguard.Log
import java.util.concurrent.Executors

/** One wallpaper, ready to draw with. */
class CalmLook(val key: String, val plan: CalmPlan, val wall: Bitmap, val homeGlass: Bitmap, val menuBack: Bitmap, val menuGlass: Bitmap)

/**
 * The prepared wallpaper, made once on a background thread and kept while the app runs. Screens ask with [want]: they get what
 * is ready (the last one, while a new one is being made) and are told when the new one is.
 */
object CalmState {
    @Volatile var ready: CalmLook? = null
        private set
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "calm-glass").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val ui by lazy { Handler(Looper.getMainLooper()) }
    private var making: String? = null
    private val waiting = ArrayList<() -> Unit>()
    /** Told when a wallpaper could not be prepared, so that the phone can go back to Nokia. */
    var onFailed: ((Throwable) -> Unit)? = null

    fun want(c: Context, wall: String, accent: String, onReady: () -> Unit): CalmLook? {
        val choice = when (accent) { "second" -> 1; "third" -> 2; else -> 0 }
        val key = Walls.key(c, wall) + "/" + choice
        val now = ready
        if (now?.key == key) return now
        synchronized(this) {
            waiting.add(onReady)
            if (making == key) return now
            making = key
        }
        val app = c.applicationContext
        worker.execute {
            try {
                val started = System.currentTimeMillis()
                val made = make(app, key, wall, choice)
                Log.log(app, "calm: wallpaper $wall prepared in ${System.currentTimeMillis() - started} ms")
                ui.post {
                    ready = made
                    val tell = synchronized(this) { if (making == key) making = null; waiting.toList().also { waiting.clear() } }
                    tell.distinct().forEach { it() }
                }
            } catch (e: Throwable) { // out of memory included: calm cards must never take the home screen down with it
                Log.log(app, "calm: wallpaper $wall failed: ${e.javaClass.simpleName}")
                ui.post { synchronized(this) { making = null; waiting.clear() }; onFailed?.invoke(e) }
            }
        }
        return now
    }

    private fun make(c: Context, key: String, wall: String, choice: Int): CalmLook {
        val bmp = Walls.paint(c, wall)
        val px = IntArray(Glass.W * Glass.H).also { bmp.getPixels(it, 0, Glass.W, 0, 0, Glass.W, Glass.H) }
        val plan = CalmPlan.make(px, choice)
        fun picture(a: IntArray) = Bitmap.createBitmap(a, Glass.W, Glass.H, Bitmap.Config.ARGB_8888)
        return CalmLook(key, plan, bmp, picture(plan.homeGlass), picture(plan.menuBack), picture(plan.menuGlass))
    }
}
