package io.github.durkimat.phoneguard.calm

/**
 * Where calm cards' boxes on Home lie (design pixels, before the chrome's shift): one width, and the same gap between each. What is
 * in them keeps the places Home has in every theme.
 */
object HomeCards {
    const val LEFT = 12f
    const val RIGHT = 468f
    const val GAP = 7f
    const val ROUND = 20f
    /** (top, bottom) from the top of Home down. */
    private val data = 58f to 98f
    private val weather = (data.second + GAP) to 167f
    private val clock = (weather.second + GAP) to 367f
    private val now = (clock.second + GAP) to 478f
    private val badge = (now.second + GAP) to 546f
    val inOrder = listOf("data", "weather", "clock", "now", "badge")

    fun of(kind: String): Pair<Float, Float> = when (kind) { "data" -> data; "weather" -> weather; "now" -> now; "badge" -> badge; else -> clock }
}
