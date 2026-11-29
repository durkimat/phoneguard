package io.github.durkimat.phoneguard.calm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import java.io.File
import java.util.Random
import kotlin.math.sin

/** The wallpapers: our own calm pictures, drawn here so that nothing is borrowed, and one photo of the child's. All 480 by 640. */
object Walls {
    fun photoFile(c: Context): File = File(c.createDeviceProtectedStorageContext().filesDir, "calm-wall.jpg")
    fun photoThere(c: Context): Boolean = photoFile(c).length() > 0

    /** A photo that is not there is stood in for by a drawn picture. */
    fun safe(c: Context, id: String): String = if (id == "photo" && !photoThere(c)) "dusk" else id

    /** A name that changes when the picture would: the photo's changes with the file. */
    fun key(c: Context, id: String): String = if (id == "photo") "photo:" + photoFile(c).lastModified() else id

    fun paint(context: Context, id: String): Bitmap {
        if (id == "photo") BitmapFactory.decodeFile(photoFile(context).path)?.let { return if (it.width == Glass.W && it.height == Glass.H) it else Bitmap.createScaledBitmap(it, Glass.W, Glass.H, true) }
        val out = Bitmap.createBitmap(Glass.W, Glass.H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun sky(vararg stops: Pair<Float, Long>) {
            p.shader = LinearGradient(0f, 0f, 0f, 640f, stops.map { it.second.toInt() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 480f, 640f, p); p.shader = null
        }
        fun hill(y: Float, rise: Float, colour: Long, phase: Float) {
            val path = Path().apply {
                moveTo(0f, 640f)
                var x = 0f
                while (x <= 480f) { lineTo(x, y + sin(x / 76f + phase) * rise + sin(x / 33f + phase * 2) * rise * .3f); x += 8f }
                lineTo(480f, 640f); close()
            }
            p.color = colour.toInt(); c.drawPath(path, p)
        }
        fun disc(x: Float, y: Float, r: Float, colour: Long) { p.color = colour.toInt(); c.drawCircle(x, y, r, p) }
        when (id) {
            "shore" -> {
                sky(0f to 0xFFCFEAFF, .5f to 0xFFF4FBFF, .62f to 0xFFBFE7EA, .7f to 0xFFF7ECD2, 1f to 0xFFE8D3A6)
                disc(104f, 150f, 48f, 0xFFFFF6C9); hill(396f, 7f, 0xFF8FD0D6, 2f); hill(436f, 12f, 0xFFF1E2BD, 4f); hill(548f, 18f, 0xFFDFC793, 1f)
            }
            "hills" -> {
                sky(0f to 0xFF163A4A, .5f to 0xFF3F7F79, .72f to 0xFFB7CF9A, 1f to 0xFFE0DCA6)
                disc(118f, 330f, 40f, 0xFFF3EFC4); hill(430f, 34f, 0xFF3C7A55, 2.4f); hill(492f, 30f, 0xFF285A42, .6f); hill(556f, 26f, 0xFF163A2E, 4.2f)
            }
            "night" -> {
                sky(0f to 0xFF05081A, .6f to 0xFF141C44, 1f to 0xFF2A2F5E)
                val r = Random(12); repeat(90) { disc(r.nextFloat() * 480, r.nextFloat() * 420, .6f + r.nextFloat() * 1.3f, 0xB0FFFFFF) }
                disc(362f, 128f, 34f, 0xFFF1EFE0); disc(348f, 118f, 31f, 0xFF090E26); hill(500f, 22f, 0xFF11142E, 1.7f); hill(566f, 18f, 0xFF070918, 3.9f)
            }
            "dusk" -> {
                sky(0f to 0xFF17234F, .45f to 0xFF6A4A86, .68f to 0xFFE3877A, 1f to 0xFFF3B17C)
                disc(346f, 352f, 62f, 0xFFFFD9A0); hill(420f, 30f, 0xFF58427A, 1f); hill(478f, 36f, 0xFF352F63, 3.1f); hill(548f, 28f, 0xFF1B1D43, 5f)
            }
            else -> c.drawColor(0xFF24303C.toInt()) // plain slate, and what a missing photo falls back to
        }
        return out
    }
}
