package io.github.durkimat.phoneguard.calm

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.gallery.Pictures
import io.github.durkimat.phoneguard.launcher.Key
import io.github.durkimat.phoneguard.launcher.KeyMap
import io.github.durkimat.phoneguard.launcher.LauncherActivity

/** Places a chosen photo on the screen, then keeps that view of it as the calm cards wallpaper. */
class WallCropActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_URI = "uri"
        fun intent(c: Context, uri: String): Intent = Intent(c, WallCropActivity::class.java).putExtra(EXTRA_URI, uri)
    }

    private var photo: Bitmap? = null
    private var crop: WallCrop? = null
    private var words = "Opening..."
    private lateinit var view: View
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        view = object : View(this) {
            private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            private val strip = Paint().apply { color = 0xB0101418.toInt() }
            private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 }
            override fun onDraw(c: Canvas) {
                val u = width / 480f
                c.drawColor(0xFF101418.toInt())
                val b = photo; val k = crop
                if (b != null && k != null) c.drawBitmap(b, Matrix().apply { setScale(k.scale * u, k.scale * u); postTranslate(k.x * u, k.y * u) }, smooth)
                fun label(s: String, x: Float, y: Float, size: Float, align: Paint.Align) { text.textSize = size * u; text.textAlign = align; c.drawText(s, x * u, y * u, text) }
                c.drawRect(RectF(0f, 0f, 480 * u, 96 * u), strip); c.drawRect(RectF(0f, 576 * u, 480 * u, 640 * u), strip)
                label("Place your photo", 240f, 42f, 30f, Paint.Align.CENTER)
                label(if (b == null) words else "Move: D-pad   Zoom: * and #", 240f, 78f, 22f, Paint.Align.CENTER)
                if (b != null) label("Use", 18f, 617f, 28f, Paint.Align.LEFT)
                label("Back", 462f, 617f, 28f, Paint.Align.RIGHT)
            }
        }
        setContentView(view)
        val uri = intent.getStringExtra(EXTRA_URI) ?: return finish()
        Thread {
            // twice the screen is enough to zoom into without holding a whole camera picture in memory
            val b = try { Pictures.load(this, uri, false, 1440) } catch (_: Throwable) { null }
            runOnUiThread {
                if (b == null) words = "Cannot open that picture" else { photo = b; crop = WallCrop(b.width, b.height) }
                view.invalidate()
            }
        }.start()
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        val mapped = KeyMap.of(ev.keyCode) ?: return super.dispatchKeyEvent(ev)
        if (ev.action == KeyEvent.ACTION_DOWN) perform(mapped.first)
        return true
    }

    private fun perform(key: Key) {
        when (key) {
            Key.SOFT_RIGHT -> finish()
            Key.END -> { startActivity(LauncherActivity.homeIntent(this)); finish() }
            Key.OK, Key.SOFT_LEFT -> save()
            else -> if (crop?.onKey(key) == true) view.invalidate()
        }
    }

    private fun save() {
        val b = photo ?: return; val k = crop ?: return
        if (saving) return
        saving = true
        val out = Bitmap.createBitmap(Glass.W, Glass.H, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, Matrix().apply { setScale(k.scale, k.scale); postTranslate(k.x, k.y) }, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        try {
            val file = Walls.photoFile(this); val part = java.io.File(file.path + ".part")
            part.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            if (!part.renameTo(file)) throw java.io.IOException("rename")
            createDeviceProtectedStorageContext().getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("opt_calm_wall", "photo").apply()
        } catch (e: Exception) { Log.log(this, "calm: saving the wallpaper photo failed ${e.javaClass.simpleName}") }
        startActivity(LauncherActivity.homeIntent(this)); finish()
    }

    /** The left key under the screen reaches us through the key router, as it does for the camera and gallery. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        io.github.durkimat.phoneguard.incall.LeftKey.camera = if (hasFocus) ({ view.post { perform(Key.SOFT_LEFT) }; Unit }) else null
    }

    override fun onDestroy() { io.github.durkimat.phoneguard.incall.LeftKey.camera = null; super.onDestroy() }
}
