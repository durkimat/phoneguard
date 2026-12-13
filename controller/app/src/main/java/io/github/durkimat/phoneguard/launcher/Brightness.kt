package io.github.durkimat.phoneguard.launcher

import android.content.Context
import android.provider.Settings
import io.github.durkimat.phoneguard.Log

/** The screen's brightness, in the few steps Settings offers. The dimmest is still readable. */
object Brightness {
    private val levels = intArrayOf(10, 40, 90, 160, 255)

    fun read(c: Context): Int {
        val now = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 90)
        return levels.indices.minBy { kotlin.math.abs(levels[it] - now) } + 1
    }

    fun set(c: Context, step: Int) {
        try {
            Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, levels[step.coerceIn(1, levels.size) - 1])
        } catch (e: Exception) { Log.log(c, "brightness: ${e.javaClass.simpleName}") }
    }
}
