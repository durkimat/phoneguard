package io.github.durkimat.phoneguard.calm

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Picture
import android.os.SystemClock
import io.github.durkimat.phoneguard.launcher.LauncherModel
import io.github.durkimat.phoneguard.launcher.Screen

/**
 * The movement between screens: a slide, or blocks closing over the old screen and opening on the new one; going back plays it the
 * other way round. Each frame is recorded as a picture, so the screen left behind is still there to move. A key never waits: it
 * ends whatever is moving ([finish]).
 */
class CalmMotion {
    /** What moves between screens: the wallpaper, which never slides, and the content over it. */
    class Layers(val back: Picture, val body: Picture)

    private var shown: Layers? = null
    private var from: Layers? = null
    private var screen: Screen? = null
    private var depth = 0
    private var started = 0L
    private var length = 0L
    private var back = false
    private var blocks = false
    private var fade = false
    private val paint = Paint()

    fun finish() { from = null }

    /**
     * Draws [now] for [m] on [c], with [fixed] (the status line and the labels of the two keys) over it. Those never move: only
     * the content between them does, and the wallpaper behind it fades from one to the next. True while something is moving.
     */
    fun draw(c: Canvas, now: Layers, fixed: Picture, m: LauncherModel, width: Int, height: Int, colour: Int): Boolean {
        val last = shown
        if (last != null && screen != null && (m.screen != screen || m.depth != depth)) {
            val setting = m.style.calmMotion
            // calls and alarms appear at once; games draw their own movement
            val still = setting == "off" || !m.animationsOn() || m.screen in AT_ONCE || screen in AT_ONCE
            if (still) from = null else {
                from = last; started = SystemClock.uptimeMillis()
                back = m.depth < depth
                fade = setting == "reduced" || (m.depth == depth)
                blocks = !fade && m.style.calmTrans == "blocks"
                length = if (fade) FADE_MS else if (blocks) BLOCKS_MS else SLIDE_MS
            }
        }
        shown = now; screen = m.screen; depth = m.depth
        val old = from
        val p = if (old == null) 1f else ((SystemClock.uptimeMillis() - started).toFloat() / length).coerceIn(0f, 1f)
        val moving = old != null && p < 1f
        if (old == null || !moving) { from = null; c.drawPicture(now.back); c.drawPicture(now.body) }
        else {
            val top = 46f * width / 480f; val bottom = 576f * width / 480f
            fun faded(picture: Picture, alpha: Float) { c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * alpha).toInt()); c.drawPicture(picture); c.restore() }
            if (blocks) {
                val side = if (p < .5f) old else now
                c.drawPicture(side.back); c.drawPicture(side.body)
                drawBlocks(c, p, width, top, bottom, colour)
            } else {
                c.drawPicture(old.back); faded(now.back, p)
                if (fade) { faded(old.body, 1 - p); faded(now.body, p) }
                else {
                    val eased = 1 - (1 - p) * (1 - p) * (1 - p)
                    val way = if (back) -1 else 1
                    // going back, the screen being left is drawn on top and moves off, uncovering the one beneath
                    val order = if (back) listOf(now.body to way * (1 - eased), old.body to -way * eased) else listOf(old.body to -way * eased, now.body to way * (1 - eased))
                    c.save(); c.clipRect(0f, top, width.toFloat(), bottom)
                    for ((picture, at) in order) { c.save(); c.translate(at * width, 0f); c.clipRect(0f, 0f, width.toFloat(), height.toFloat()); c.drawPicture(picture); c.restore() }
                    c.restore()
                }
            }
        }
        c.drawPicture(fixed)
        return moving
    }

    private fun drawBlocks(c: Canvas, p: Float, width: Int, top: Float, bottom: Float, colour: Int) {
        val cover = if (p < .5f) p * 2 else (1 - p) * 2
        // a deep shade of the wallpaper's colour, as the prototype had it
        paint.color = CalmState.ready?.plan?.hue?.let { Glass.hsl(it.h, it.s, 13f) } ?: colour
        val size = BLOCK * width / 480f
        val cols = Math.ceil((width / size).toDouble()).toInt(); val rows = Math.ceil(((bottom - top) / size).toDouble()).toInt()
        c.save(); c.clipRect(0f, top, width.toFloat(), bottom)
        for (y in 0 until rows) for (x in 0 until cols) {
            val along = if (back) 1 - y.toFloat() / rows else y.toFloat() / rows
            val threshold = (ORDER[(y % 4) * 4 + (x % 4)] + 1) / 17f * .75f + along * .25f
            if (cover * 1.02f >= threshold) c.drawRect(x * size, top + y * size, (x + 1) * size + .5f, top + (y + 1) * size + .5f, paint)
        }
        c.restore()
    }

    private companion object {
        const val SLIDE_MS = 220L
        const val BLOCKS_MS = 560L
        const val FADE_MS = 150L
        /** The size of a block on the 480 wide design. */
        const val BLOCK = 32f
        /** The order the blocks of each four by four square appear in. */
        val ORDER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        val AT_ONCE = setOf(Screen.RING, Screen.CALL, Screen.POWERMENU, Screen.SNAKE, Screen.SHOOTER)
    }
}
