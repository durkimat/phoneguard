package io.github.durkimat.phoneguard.calm

/**
 * The way back to Nokia if calm cards keeps going wrong. A start counts as a strike until the theme has then run for a while
 * without trouble, but strikes only add up across crashes ([sinceLast]): a phone restarted twice in a minute has no fault. Three strikes in a row, or one failure while drawing, and the phone shows Nokia instead. Choosing the theme
 * again, or a new version of the app, gives it another go. The person's choice of theme is never changed. Plain data, so it can
 * be tested; the activity keeps it in preferences.
 */
data class CalmGuard(val version: String, val strikes: Int = 0) {
    val blocked: Boolean get() = strikes >= LIMIT
    fun forVersion(now: String): CalmGuard = if (now == version) this else CalmGuard(now)
    /** Before the next start is counted: unless the app has crashed or hung since the last one was, the earlier strikes are forgotten. */
    fun sinceLast(crashed: Boolean): CalmGuard = if (blocked || crashed) this else copy(strikes = 0)
    /** Calm cards is about to be shown by a fresh start of the app. */
    fun started(): CalmGuard = copy(strikes = strikes + 1)
    /** It has run for [HEALTHY_AFTER_MS] without trouble. */
    fun healthy(): CalmGuard = if (blocked) this else copy(strikes = 0)
    fun failed(): CalmGuard = copy(strikes = LIMIT)
    fun chosenAgain(): CalmGuard = copy(strikes = 0)

    companion object {
        const val LIMIT = 3
        const val HEALTHY_AFTER_MS = 30_000L
    }
}
