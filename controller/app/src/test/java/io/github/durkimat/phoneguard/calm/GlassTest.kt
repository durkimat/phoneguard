package io.github.durkimat.phoneguard.calm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class GlassTest {
    private fun filled(c: Int) = IntArray(Glass.W * Glass.H) { c }
    /** A difficult picture: hard-edged blocks of black, white and strong colours. */
    private fun busy(seed: Long): IntArray {
        val r = Random(seed); val px = filled(0xFF2B6DF0.toInt())
        val cols = intArrayOf(-0x1, 0xFF101010.toInt(), 0xFFFFE312.toInt(), 0xFFFF2E63.toInt(), 0xFF00C2FF.toInt(), 0xFF35D04A.toInt(), 0xFF7A1FD0.toInt())
        repeat(400) {
            val x = r.nextInt(Glass.W); val y = r.nextInt(Glass.H); val w = 6 + r.nextInt(60); val h = 4 + r.nextInt(30); val c = cols[r.nextInt(cols.size)]
            for (j in y until minOf(y + h, Glass.H)) for (i in x until minOf(x + w, Glass.W)) px[j * Glass.W + i] = c
        }
        return px
    }

    private fun worst(px: IntArray, text: Int) = px.minOf { Glass.contrast(Glass.luminance(text), Glass.luminance(it)) }

    @Test fun everyPixelOfBothGlassPicturesKeepsTheWordsReadable() {
        for (wall in listOf(busy(41), busy(7), filled(-0x1), filled(0xFF000000.toInt()), filled(0xFF808080.toInt()), filled(0xFFE3877A.toInt()))) {
            val p = CalmPlan.make(wall)
            assertTrue("home ${worst(p.homeGlass, p.ink)}", worst(p.homeGlass, p.ink) >= 4.5)
            assertTrue("menu ${worst(p.menuGlass, p.ink)}", worst(p.menuGlass, p.ink) >= 4.5)
            assertTrue(Glass.contrast(Glass.luminance(p.selected), Glass.luminance(p.onSelected)) >= 4.5)
            assertTrue(Glass.contrast(Glass.luminance(p.paper), Glass.luminance(p.ink)) >= 4.5)
        }
    }

    @Test fun palePicturesGetDarkWordsAndDarkPicturesLightOnes() {
        assertTrue(CalmPlan.make(filled(0xFFEAF6FF.toInt())).pale)
        assertFalse(CalmPlan.make(filled(0xFF1B1D43.toInt())).pale)
    }

    @Test fun aPixelThatNeedsNoHelpHasOnlyTheLightTint() {
        val g = Glass.glass(intArrayOf(0xFF000000.toInt()), -0x1, 0xFF101020.toInt())
        assertEquals(Glass.mix(0xFF000000.toInt(), 0xFF101020.toInt(), Glass.FLOOR), g[0])
    }

    @Test fun theBlurKeepsAPlainPictureAndSoftensAnEdge() {
        val plain = filled(0xFF336699.toInt())
        assertTrue(Glass.blur(plain, Glass.W, Glass.H, 9).all { it == 0xFF336699.toInt() })
        val half = IntArray(Glass.W * Glass.H) { if (it % Glass.W < 240) 0xFF000000.toInt() else -0x1 }
        val mid = Glass.blur(half, Glass.W, Glass.H, 9)[320 * Glass.W + 240] and 255
        assertTrue("$mid", mid in 90..170)
    }

    @Test fun coloursAreTakenFromThePictureAndAGreyOneGetsAQuietBlue() {
        assertEquals(listOf(Glass.Hue(210f, 22f)), Glass.accents(filled(0xFF777777.toInt())))
        val two = IntArray(Glass.W * Glass.H) { if (it < Glass.W * Glass.H * 3 / 4) 0xFF2060D0.toInt() else 0xFFD04020.toInt() }
        val hues = Glass.accents(two)
        assertEquals(2, hues.size); assertTrue(hues[0].h in 200f..240f); assertTrue(hues[1].h < 30f)
        assertEquals(hues[1], CalmPlan.make(two, 1).hue); assertEquals(hues[0], CalmPlan.make(two, 2).hue)
    }

    @Test fun hslMatchesKnownColours() {
        assertEquals(0xFFFF0000.toInt(), Glass.hsl(0f, 100f, 50f)); assertEquals(0xFF00FF00.toInt(), Glass.hsl(120f, 100f, 50f)); assertEquals(-0x1, Glass.hsl(200f, 40f, 100f))
    }
}
