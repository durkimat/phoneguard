package io.github.durkimat.phoneguard.calm

import io.github.durkimat.phoneguard.launcher.Key

/** Which part of a photo becomes the wallpaper: it always fills the 480 by 640 screen; the D-pad moves it, # and * zoom. */
class WallCrop(private val width: Int, private val height: Int) {
    /** Screen pixels per photo pixel when the photo only just fills the screen. */
    private val fill = maxOf(Glass.W.toFloat() / width, Glass.H.toFloat() / height)
    var zoom = 1f
        private set
    val scale: Float get() = fill * zoom
    /** Where the photo's top left corner lands on the screen: never right of or below the screen's own. */
    var x = (Glass.W - width * fill) / 2
        private set
    var y = (Glass.H - height * fill) / 2
        private set

    /** True when the key changed something. */
    fun onKey(key: Key): Boolean {
        val before = Triple(x, y, zoom)
        when (key) {
            // the arrows move what is looked at: Right shows more of the picture's right-hand side
            Key.LEFT -> x += STEP
            Key.RIGHT -> x -= STEP
            Key.UP -> y += STEP
            Key.DOWN -> y -= STEP
            Key.POUND -> zoomTo(zoom * 1.2f)
            Key.STAR -> zoomTo(zoom / 1.2f)
            else -> return false
        }
        keepFilled()
        return before != Triple(x, y, zoom)
    }

    /** Zooms about the middle of the screen. */
    private fun zoomTo(to: Float) {
        val new = to.coerceIn(1f, MAX_ZOOM)
        val k = new / zoom
        x = Glass.W / 2f - (Glass.W / 2f - x) * k; y = Glass.H / 2f - (Glass.H / 2f - y) * k
        zoom = new
    }

    private fun keepFilled() {
        x = x.coerceIn(minOf(0f, Glass.W - width * scale), 0f)
        y = y.coerceIn(minOf(0f, Glass.H - height * scale), 0f)
    }

    private companion object { const val STEP = 24f; const val MAX_ZOOM = 3f }
}
