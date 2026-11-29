package io.github.durkimat.phoneguard.music

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

/** Draws a picture whole, never cropped, with softly rounded corners. A station's logo sits on white, with room round it. */
object ArtDraw {
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 }

    /** Into the box from ([l], [t]) to ([r], [b]), in canvas pixels. [round] is the corner's size. */
    fun draw(c: Canvas, bitmap: Bitmap, logo: Boolean, l: Float, t: Float, r: Float, b: Float, round: Float, fill: Boolean = false) {
        val pad = if (logo) (r - l) * .07f else 0f
        if (logo) c.drawRoundRect(RectF(l, t, r, b), round, round, card)
        // [fill] covers the whole box, trimming what overhangs; otherwise the whole picture is shown
        val across = (r - l - 2 * pad) / bitmap.width; val down = (b - t - 2 * pad) / bitmap.height
        val k = if (fill) maxOf(across, down) else minOf(across, down)
        val w = if (fill) r - l else bitmap.width * k; val h = if (fill) b - t else bitmap.height * k
        val x = (l + r - w) / 2; val y = (t + b - h) / 2
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((l + r - bitmap.width * k) / 2, (t + b - bitmap.height * k) / 2) })
        picture.shader = shader
        c.drawRoundRect(RectF(x, y, x + w, y + h), if (logo) 0f else round, if (logo) 0f else round, picture)
        picture.shader = null
    }
}
