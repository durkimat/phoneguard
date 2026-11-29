package io.github.durkimat.phoneguard.calm

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The picture work behind calm cards, on plain pixel arrays with nothing from Android, so it can be tested. The method is the
 * agreed prototype's (docs/design/calm-cards-prototype.html): a highlight colour is taken from the wallpaper, and each wallpaper
 * gets "glass" pictures, made once, in which every pixel has a light tint and only a pixel that would take the words under
 * 4.5 : 1 has more. A box on screen is then just a window onto the glass picture.
 */
object Glass {
    const val W = 480
    const val H = 640
    /** The least tint a box has, so that it looks like glass even where the words would read without it. */
    const val FLOOR = 0.18f
    /** What the glass is made to give: a little over the 4.5 : 1 it promises, to allow for rounding. */
    const val WANT = 4.6

    private val LIN = DoubleArray(256) { val v = it / 255.0; if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4) }
    fun luminance(r: Int, g: Int, b: Int): Double = .2126 * LIN[r] + .7152 * LIN[g] + .0722 * LIN[b]
    fun luminance(c: Int): Double = luminance(c shr 16 and 255, c shr 8 and 255, c and 255)
    fun contrast(a: Double, b: Double): Double = (max(a, b) + .05) / (min(a, b) + .05)

    fun mix(under: Int, over: Int, a: Float): Int {
        fun ch(s: Int) = ((under shr s and 255) + ((over shr s and 255) - (under shr s and 255)) * a).roundToInt().coerceIn(0, 255)
        return (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** A colour from hue (degrees), saturation and lightness (per cent). */
    fun hsl(h: Float, s: Float, l: Float): Int {
        val sf = s / 100f; val lf = l / 100f
        val a = sf * min(lf, 1 - lf)
        fun ch(n: Int): Int { val k = (n + h / 30f) % 12f; return (255 * (lf - a * max(-1f, minOf(k - 3, 9 - k, 1f)))).roundToInt().coerceIn(0, 255) }
        return (255 shl 24) or (ch(0) shl 16) or (ch(8) shl 8) or ch(4)
    }

    /** A soft blur of about [sigma] pixels: three passes of a running average, across then down. Edges repeat. */
    fun blur(src: IntArray, w: Int, h: Int, sigma: Int): IntArray {
        if (sigma <= 0) return src.copyOf()
        var a = src.copyOf(); var b = IntArray(src.size)
        repeat(3) {
            pass(a, b, w, h, sigma, 1, w)
            pass(b, a, h, w, sigma, w, 1)
        }
        return a
    }

    private fun pass(from: IntArray, to: IntArray, length: Int, lines: Int, r: Int, step: Int, lineStep: Int) {
        val n = 2 * r + 1
        for (line in 0 until lines) {
            val base = line * lineStep
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) { val p = from[base + i.coerceIn(0, length - 1) * step]; sr += p shr 16 and 255; sg += p shr 8 and 255; sb += p and 255 }
            for (i in 0 until length) {
                to[base + i * step] = (255 shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val add = from[base + min(i + r + 1, length - 1) * step]; val drop = from[base + max(i - r, 0) * step]
                sr += (add shr 16 and 255) - (drop shr 16 and 255); sg += (add shr 8 and 255) - (drop shr 8 and 255); sb += (add and 255) - (drop and 255)
            }
        }
    }

    /**
     * Every pixel gets [FLOOR] of [shade]; one that would still leave [text] under [WANT] : 1 gets just enough more. Dark parts
     * (light parts, under dark words) stay clear, and only the troublesome spots are toned down.
     */
    fun glass(src: IntArray, text: Int, shade: Int, floor: Float = FLOOR): IntArray {
        val tl = luminance(text); val light = tl > luminance(shade)
        val limit = if (light) (tl + .05) / WANT - .05 else (tl + .05) * WANT - .05
        fun fine(c: Int) = luminance(c).let { if (light) it <= limit else it >= limit }
        return IntArray(src.size) { i ->
            var out = mix(src[i], shade, floor)
            if (!fine(out)) {
                var lo = floor; var hi = 1f
                repeat(8) { val m = (lo + hi) / 2; if (fine(mix(src[i], shade, m))) hi = m else lo = m }
                out = mix(src[i], shade, hi)
            }
            out
        }
    }

    /** Every [step]th pixel of an area. */
    fun samples(px: IntArray, x: Int, y: Int, w: Int, h: Int, step: Int = 3): IntArray {
        val out = ArrayList<Int>()
        var n = 0
        for (j in y until min(y + h, H)) for (i in x until min(x + w, W)) { if (n % step == 0) out.add(px[j * W + i]); n++ }
        return out.toIntArray()
    }

    /** The weakest shade (0..1) that gives every sample at least [want] : 1 under [text]. */
    fun shadeNeeded(s: IntArray, text: Int, shade: Int, want: Double = 4.5): Float {
        val tl = luminance(text)
        fun worst(a: Float) = s.minOf { contrast(tl, luminance(mix(it, shade, a))) }
        if (worst(0f) >= want) return 0f
        var lo = 0f; var hi = 1f
        repeat(9) { val m = (lo + hi) / 2; if (worst(m) >= want) hi = m else lo = m }
        return hi
    }

    /** How much light and dark change within an area. */
    fun busyness(s: IntArray): Double {
        val l = s.map { cbrt(luminance(it)) }; val mean = l.average()
        return sqrt(l.sumOf { (it - mean) * (it - mean) } / l.size)
    }

    /** Fine detail: how far a picture is from a very blurred copy of itself. A smooth gradient scores low however wide its range. */
    fun detail(px: IntArray, soft: IntArray): Double {
        val a = samples(px, 0, 46, W, 530); val b = samples(soft, 0, 46, W, 530)
        var t = 0.0
        for (i in a.indices) t += abs(cbrt(luminance(a[i])) - cbrt(luminance(b[i])))
        return t / a.size
    }

    /** A colour taken from a picture, as hue and saturation. */
    data class Hue(val h: Float, val s: Float)

    /** Up to three clearly different colours in the picture, the one there is most of first. A grey picture gets a quiet blue. */
    fun accents(px: IntArray): List<Hue> {
        val weight = DoubleArray(24); val sat = DoubleArray(24)
        var i = 0
        while (i < px.size) {
            val r = (px[i] shr 16 and 255) / 255f; val g = (px[i] shr 8 and 255) / 255f; val b = (px[i] and 255) / 255f
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val c = mx - mn
            i += 97
            if (c < .08f) continue
            var h = when (mx) { r -> ((g - b) / c) % 6; g -> (b - r) / c + 2; else -> (r - g) / c + 4 }
            h = (h * 60 + 360) % 360
            val w = c * (1 - abs(mx + mn - 1))
            val room = 1 - abs(mx + mn - 1)
            val bin = (h / 15).toInt().coerceIn(0, 23)
            weight[bin] += w.toDouble(); sat[bin] += (w * min(1f, c / (if (room == 0f) 1f else room))).toDouble()
        }
        val chosen = ArrayList<Int>()
        for (bin in weight.indices.sortedByDescending { weight[it] }) {
            if (chosen.size == 3 || weight[bin] <= 0 || weight[bin] < weight.max() * .08) break
            if (chosen.all { min(abs(it - bin), 24 - abs(it - bin)) >= 3 }) chosen.add(bin) // at least 45 degrees apart
        }
        if (chosen.isEmpty()) return listOf(Hue(210f, 22f))
        return chosen.map { Hue(it * 15f + 7, (100 * sat[it] / weight[it]).toFloat().coerceIn(30f, 65f).roundToInt().toFloat()) }
    }
}
