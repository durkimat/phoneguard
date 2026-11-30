package io.github.durkimat.phoneguard.keys

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.core.Mixer

/**
 * The mixer panel over whatever is in front: every volume at once. It never takes focus; the side-button service hands it the keys while it is
 * open. It closes with Back or the right key, by itself after a few seconds without a key, when a call or an alarm rings, or when the screen goes off.
 * What it shows is decided by [Mixer]; the changes are made by [VolumeBar], which owns the volumes.
 */
class VolumeMixer(private val svc: AccessibilityService, private val volumes: VolumeBar) {
    private val ui = Handler(Looper.getMainLooper())
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: Panel? = null
    private var selected = 0
    private var now: Mixer.Now? = null
    /** Keys whose press the mixer took: their release is its too, even if the press closed it. */
    private val taken = HashSet<Int>()

    val open: Boolean get() = view != null

    private val idle = Runnable { close() }
    private val watch = object : Runnable {
        override fun run() {
            if (view == null) return
            val awake = try { svc.getSystemService(android.os.PowerManager::class.java).isInteractive } catch (_: Exception) { true }
            if (!awake || volumes.ringing() || io.github.durkimat.phoneguard.alarm.RingState.sounding) close() else ui.postDelayed(this, 400)
        }
    }

    /** True when the key is the mixer's (it opens it, or works it while open) and nothing else should see it. */
    fun onKey(ev: KeyEvent): Boolean {
        val code = ev.keyCode
        if (ev.action == KeyEvent.ACTION_UP) return taken.remove(code)
        if (ev.action != KeyEvent.ACTION_DOWN) return false
        if (!open) {
            if (code != KeyEvent.KEYCODE_DPAD_DOWN || ev.repeatCount != 0 || !volumes.offering) return false
            taken += code; show(volumes.offeredRow); return true
        }
        if (volumes.ringing()) { close(); return false }
        val first = ev.repeatCount == 0
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { selected = Mixer.move(selected, code == KeyEvent.KEYCODE_DPAD_DOWN); redraw() }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_VOLUME_DOWN -> change(false)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_VOLUME_UP -> change(true)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) tick()
            KeyEvent.KEYCODE_BACK -> if (first) close()
            KeyEvent.KEYCODE_MENU -> { } // the left key has no label here, so it does nothing
            else -> { close(); return false } // anything else closes the mixer and goes where it was going
        }
        taken += code
        if (open) wake()
        return true
    }

    private fun show(row: Int) {
        selected = row
        volumes.hideBar()
        val panel = Panel(svc)
        // down to where the app in front ends, so that "Close" lies over its two key labels (a navigation bar, where there is one, stays below)
        val height = try { wm.currentWindowMetrics.let { m -> m.bounds.height() - m.windowInsets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom } } catch (_: Exception) { WindowManager.LayoutParams.MATCH_PARENT }
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        try { wm.addView(panel, lp) } catch (e: Exception) { Log.log(svc, "volume mixer: ${e.javaClass.simpleName}"); return }
        view = panel; now = null
        Log.log(svc, "volume mixer: open on row $row")
        reread(); wake(); ui.removeCallbacks(watch); ui.postDelayed(watch, 400)
    }

    fun close() {
        ui.removeCallbacks(idle); ui.removeCallbacks(watch)
        view?.let { try { wm.removeView(it) } catch (_: Exception) { }; Log.log(svc, "volume mixer: closed") }
        view = null
    }

    private fun wake() { ui.removeCallbacks(idle); ui.postDelayed(idle, 5_000) }
    private fun reread() = volumes.read { n -> now = n; redraw() }
    private fun redraw() { val n = now ?: return; view?.set(n, selected) }

    private fun change(up: Boolean) {
        val row = now?.let { Mixer.rows(it).getOrNull(selected) } ?: return
        if (row.levelLive) volumes.change(row.id, up) { n -> now = n; redraw() }
    }

    private fun tick() {
        val row = now?.let { Mixer.rows(it).getOrNull(selected) } ?: return
        val on = row.vibrate ?: return
        if (row.tickLive) volumes.setTick(row.id, !on) { n -> now = n; redraw() }
    }

    /** Drawn in the theme's colours and font, on a 480 wide grid like the launcher's screens. */
    private class Panel(private val c: Context) : View(c) {
        private var now: Mixer.Now? = null
        private var selected = 0
        private val p = Paint()

        fun set(n: Mixer.Now, row: Int) { now = n; selected = row; invalidate() }

        override fun onDraw(cv: Canvas) {
            val n = now ?: return
            val look = io.github.durkimat.phoneguard.launcher.Look.current(c)
            val t = look.colours()
            val chosen = io.github.durkimat.phoneguard.calm.CalmColours.chosen(look.theme)
            val (face, big) = VolumeBar.face(c, look)
            val u = width / 480f
            val bottom = height / u
            fun box(l: Float, top: Float, r: Float, b: Float, colour: Int, alpha: Int = 255) { p.style = Paint.Style.FILL; p.color = colour; p.alpha = alpha; p.isAntiAlias = false; cv.drawRect(l * u, top * u, r * u, b * u, p) }
            fun outline(l: Float, top: Float, r: Float, b: Float, colour: Int, alpha: Int, w: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = w * u; p.color = colour; p.alpha = alpha; p.isAntiAlias = false; cv.drawRect(l * u, top * u, r * u, b * u, p) }
            fun words(s: String, x: Float, y: Float, size: Float, colour: Int, align: Paint.Align, alpha: Int = 255, room: Float = 400f, bold: Boolean = false) {
                p.isFakeBoldText = bold; p.style = Paint.Style.FILL; p.color = colour; p.alpha = alpha; p.isAntiAlias = true; p.typeface = face; p.textAlign = align; p.textSize = size * big * u
                val wide = p.measureText(s); if (wide > room * u) p.textSize *= room * u / wide
                cv.drawText(s, x * u, y * u, p)
            }
            box(0f, 0f, 480f, bottom, t.ink, 70)
            // the panel
            box(16f, 52f, 464f, 508f, t.ink); box(20f, 56f, 460f, 504f, t.lcd)
            words("Volume", 240f, 86f, 25f, t.ink, Paint.Align.CENTER, bold = true)
            box(20f, 98f, 460f, 101f, t.ink)
            var y = 108f
            Mixer.rows(n).forEachIndexed { i, row ->
                val h = if (row.vibrate == null) 64f else 92f
                val sel = i == selected
                if (sel) box(28f, y, 452f, y + h, chosen?.first ?: t.ink)
                val fg = if (sel) chosen?.second ?: t.lcd else t.ink
                val faded = if (row.levelLive || row.word != null) 255 else 100
                words(row.name, 42f, y + 25f, 21f, fg, Paint.Align.LEFT, if (row.levelLive || row.tickLive) 255 else 100, 270f)
                row.word?.let { words(it, 438f, y + 25f, 21f, fg, Paint.Align.RIGHT, if (row.levelLive) 255 else 100, 130f) }
                val cells = row.level.max.coerceIn(1, 10)
                val filled = io.github.durkimat.phoneguard.core.VolumeLevel.blocks(row.level.cur, row.level.max, cells, row.word != null)
                val gap = 3f; val bw = (396f - gap * (cells - 1)) / cells
                for (b in 0 until cells) {
                    val l = 42f + b * (bw + gap)
                    if (b < filled) box(l, y + 35f, l + bw, y + 55f, fg, faded) else outline(l + 1f, y + 36f, l + bw - 1f, y + 54f, fg, faded, 2f)
                }
                row.vibrate?.let { on ->
                    val a = if (Mixer.tickFaded(n, row)) 100 else 255
                    outline(42f, y + 64f, 62f, y + 84f, fg, a, 3f)
                    if (on) {
                        p.style = Paint.Style.STROKE; p.strokeWidth = 4 * u; p.color = fg; p.alpha = a; p.isAntiAlias = true
                        cv.drawPath(Path().apply { moveTo(46 * u, (y + 74) * u); lineTo(51 * u, (y + 79) * u); lineTo(59 * u, (y + 69) * u) }, p)
                    }
                    words("Vibrate", 74f, y + 81f, 19f, fg, Paint.Align.LEFT, a)
                }
                y += h + 4f
            }
            Mixer.note(n)?.let { box(20f, 460f, 460f, 463f, t.ink); words(it, 240f, 490f, 18f, t.ink, Paint.Align.CENTER, 255, 420f) }
            // the keys under the screen: only the right one does anything
            box(0f, bottom - 65f, 480f, bottom, t.lcd); box(0f, bottom - 65f, 480f, bottom - 63f, t.ink)
            words("Close", 466f, bottom - 25f, 28f, t.ink, Paint.Align.RIGHT, bold = true)
        }
    }
}
