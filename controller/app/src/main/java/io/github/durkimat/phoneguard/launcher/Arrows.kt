package io.github.durkimat.phoneguard.launcher

/**
 * What the D-pad's Left and Right mean (docs/navigation-rules.md, "The keys"). The two keys under the screen always do what their
 * labels say; the D-pad moves. Every screen is one of these, and this is the only place the arrows are turned into anything else.
 */
enum class ArrowRole {
    /** A list or a menu: Right opens the highlighted row (as OK does), Left goes back. */
    LIST,
    /** Left goes back and Right does nothing: a page to read, or a list whose rows must not happen by a sideways slip (a call, power off). */
    BACK_ONLY,
    /** The screen moves sideways itself: a grid, text, a game, music, a value in a form, a calendar, a map. */
    OWN,
    /** Nothing moves sideways, and nothing may happen by accident: the call screen, a ringing alarm, the dial pad, the calculator. */
    NONE,
}

object Arrows {
    /** The key the screen should be given, or null when the press means nothing here. Keys other than Left and Right pass through. */
    fun translate(key: Key, role: ArrowRole): Key? {
        if (key != Key.LEFT && key != Key.RIGHT) return key
        return when (role) {
            ArrowRole.LIST -> if (key == Key.RIGHT) Key.OK else Key.SOFT_RIGHT
            ArrowRole.BACK_ONLY -> if (key == Key.LEFT) Key.SOFT_RIGHT else null
            ArrowRole.OWN -> key
            ArrowRole.NONE -> null
        }
    }
}
