package io.github.durkimat.phoneguard.calm

/**
 * Everything calm cards needs from one wallpaper, worked out once: the colours, whether the words are light or dark (one choice
 * for the whole theme, so that menus match Home), and three pictures: the glass for Home, and the dimmed backdrop and its glass
 * for the menus. [paper] and [ink] are what every other screen draws with, so each one takes on the theme as it stands.
 */
class CalmPlan(
    val hue: Glass.Hue,
    /** The words are dark and the boxes pale. */
    val pale: Boolean,
    val homeGlass: IntArray,
    val menuBack: IntArray,
    val menuGlass: IntArray,
    /** Whether the status line and the line of the two keys need a strip of glass behind them on Home. */
    val barsBoxed: Boolean,
) {
    val ink: Int get() = if (pale) DARK_TEXT else LIGHT_TEXT
    val paper: Int get() = Glass.hsl(hue.h, hue.s, if (pale) 93f else 11f)
    /** The highlighted row, card or answer: its background and its words. */
    val selected: Int get() = if (pale) Glass.hsl(hue.h, maxOf(hue.s, 45f), 27f) else Glass.hsl(hue.h, maxOf(hue.s, 55f), 84f)
    val onSelected: Int get() = if (pale) LIGHT_TEXT else Glass.hsl(hue.h, hue.s, 11f)

    companion object {
        const val LIGHT_TEXT = -0x1
        val DARK_TEXT = 0xFF14161C.toInt()

        /** The areas of Home that carry words (x, y, width, height). */
        private val ZONES = mapOf(
            "data" to intArrayOf(34, 58, 412, 40), "weather" to intArrayOf(34, 100, 412, 68), "clock" to intArrayOf(42, 174, 396, 204),
            "now" to intArrayOf(20, 386, 440, 92), "badges" to intArrayOf(34, 490, 412, 62), "top" to intArrayOf(0, 0, 480, 46), "keys" to intArrayOf(0, 576, 480, 64),
        )
        /** How much of the wallpaper is dimmed behind menus (the owner's "a little more should seep through"). */
        private const val DIM = .28f
        private const val MENU_BLUR = 5

        /** [choice] picks among the wallpaper's colours: 0 the one there is most of; a number past the end falls back to it. */
        fun make(wall: IntArray, choice: Int = 0): CalmPlan {
            require(wall.size == Glass.W * Glass.H)
            val hues = Glass.accents(wall)
            val hue = hues.getOrElse(choice) { hues[0] }
            val darkShade = Glass.hsl(hue.h, hue.s, 9f); val paleShade = Glass.hsl(hue.h, hue.s, 96f)
            val samples = ZONES.mapValues { (_, z) -> Glass.samples(wall, z[0], z[1], z[2], z[3]) }
            val busy = samples.values.any { Glass.busyness(it) > .11 }
            val lightCost = samples.values.sumOf { Glass.shadeNeeded(it, LIGHT_TEXT, darkShade).toDouble() }
            val darkCost = samples.values.sumOf { Glass.shadeNeeded(it, DARK_TEXT, paleShade).toDouble() }
            val pale = lightCost > darkCost + (if (busy) 1.6 else 0.0)
            val text = if (pale) DARK_TEXT else LIGHT_TEXT; val shade = if (pale) paleShade else darkShade
            // a little blur makes it glass; a busy picture needs much more, to quieten the clutter
            val homeGlass = Glass.glass(Glass.blur(wall, Glass.W, Glass.H, if (busy) 22 else 9), text, shade)
            val barsBoxed = busy || listOf("top", "keys").any { Glass.shadeNeeded(samples.getValue(it), text, shade) > .001f }
            val fine = Glass.detail(wall, Glass.blur(wall, Glass.W, Glass.H, 22)) > .09
            val back = Glass.blur(wall, Glass.W, Glass.H, if (fine) 9 else MENU_BLUR)
            val dim = if (pale) DIM * .35f else DIM // a pale picture is already close to its words' background
            for (i in back.indices) back[i] = Glass.mix(back[i], shade, dim)
            val menuGlass = Glass.glass(Glass.blur(back, Glass.W, Glass.H, if (fine) 12 else 6), text, shade)
            return CalmPlan(hue, pale, homeGlass, back, menuGlass, barsBoxed)
        }
    }
}
