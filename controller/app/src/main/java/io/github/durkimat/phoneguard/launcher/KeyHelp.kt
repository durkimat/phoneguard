package io.github.durkimat.phoneguard.launcher

/**
 * What the keys do on each screen. Shortcut hints live here and nowhere on the screens themselves, in every theme. It opens by
 * holding 0, or from "Keys help" in an Options menu that belongs to a screen with keys of its own.
 */
object KeyHelp {
    /** Screens where 0 is typed, or a call or a game is going on: holding 0 does not open the help there. */
    val noHold: Set<Screen> = setOf(Screen.WRITE, Screen.FORM, Screen.DIAL, Screen.WAPAIR, Screen.CALL, Screen.CALLMENU, Screen.RING,
        Screen.SNAKE, Screen.PAIRS, Screen.SHOOTER, Screen.SEEDS, Screen.FIRSTRUN, Screen.POWERMENU, Screen.KEYHELP)

    /** Lines of at most 22 characters, so every theme can show them whole. */
    fun lines(screen: Screen, role: ArrowRole, radio: Boolean, anyStation: Boolean): List<String> {
        val own: List<String> = when (screen) {
            Screen.HOME -> listOf("Hold right key: Music", "Numbers, * #: dial", "Green key: phone", "Up, Down: choose a", "  symbol on screen")
            Screen.MUSIC -> if (radio) listOf("OK: play or pause", "Hold OK: stop", "Left, Right: station", "Up, Down: volume", "1 to 9: preset") +
                (if (anyStation) listOf("Hold 1 to 9: save it") else emptyList()) + listOf("*: analyser bars", "0: sleep timer", "#: change source")
            else listOf("OK: play or pause", "Hold OK: stop", "Left, Right: skip", "Hold: wind back or on", "4, 6: the same", "Up, Down: volume",
                "*: analyser bars", "3: shuffle", "1: repeat", "0: sleep timer", "#: change source")
            Screen.LOCALNAMES -> listOf("OK: its songs", "#: next letter", "*: letter before")
            Screen.LOCALTRACKS -> listOf("OK: play", "Left key: delete", "#: next letter", "*: letter before")
            Screen.HOMELIB -> listOf("OK: open or play", "Left key: copy", "#: next letter", "*: letter before")
            Screen.DIAL -> listOf("OK: choose", "Green key: call", "*: * then +", "#: #")
            Screen.PLAYLISTS -> listOf("OK: play", "#: download, or remove", "*: pin or unpin")
            Screen.RADIORES -> listOf("OK: play", "*: favourite")
            Screen.TIMER -> listOf("OK: start or pause", "Up, Down: minutes", "Left, Right: 10 secs", "1 to 9: that many mins", "0: 10 minutes", "*: reset")
            Screen.STOPWATCH -> listOf("OK: start or stop", "Down or #: lap", "*: reset when stopped")
            Screen.CALC -> listOf("OK: equals", "*: + - x /", "#: decimal point", "Up: +    Down: -", "Right key: clear")
            Screen.CALMONTH -> listOf("OK: open the day", "D-pad: choose a day", "*: month before", "#: month after", "0: today")
            Screen.ALARMS -> listOf("OK: change an alarm", "#: on or off")
            Screen.NOTE -> listOf("OK: open", "0: clear this one")
            else -> emptyList()
        }
        val general = when (role) {
            ArrowRole.LIST -> listOf("Up, Down: move", "Right or OK: open", "Left: back")
            ArrowRole.BACK_ONLY -> listOf("Up, Down: move", "OK: choose", "Left: back")
            else -> emptyList()
        }
        return own + (if (own.isNotEmpty() && general.isNotEmpty()) listOf("") else emptyList()) + general +
            listOf("", "Keys under the screen", "  do what they say", "Red key: Home", "Hold 0: this help")
    }
}
