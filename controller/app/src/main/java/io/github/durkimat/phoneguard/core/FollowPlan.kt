package io.github.durkimat.phoneguard.core

/**
 * "Track now" on the phone (docs/location.md): a parent's request to report the position continuously for a while. The clock starts when the phone
 * receives it; it stops by itself when the time is up, connected or not, and carries on for what is left after a restart. A request that is over is
 * remembered, so that hearing of it again never starts it again. Pure, tested without a phone.
 */
object FollowPlan {
    const val MAX_MIN = 180
    private const val REMEMBER = 12

    data class Run(val id: String, val startedAt: Long, val mins: Int)
    data class State(val run: Run? = null, val over: List<String> = emptyList())
    /** What the companion says: the request, how long it lasts in all, and whether to stop. */
    data class Command(val id: String, val mins: Int, val stop: Boolean = false)
    /** The new state, and the run that has just ended because of this command (to be reported), if any. */
    data class Result(val state: State, val ended: Run? = null)

    fun apply(state: State, cmd: Command, now: Long): Result {
        if (cmd.id.isEmpty()) return Result(state)
        val run = state.run
        if (cmd.stop) {
            return if (run?.id == cmd.id) Result(State(null, remember(state.over, cmd.id)), run)
            else Result(state.copy(over = remember(state.over, cmd.id))) // cancelled before it got here: never start it
        }
        if (cmd.id in state.over) return Result(state)
        val mins = cmd.mins.coerceIn(1, MAX_MIN)
        if (run?.id == cmd.id) return Result(state.copy(run = run.copy(mins = mins))) // extended
        return Result(State(Run(cmd.id, now, mins), if (run != null) remember(state.over, run.id) else state.over), run)
    }

    /** Time left. Never more than the whole length, so a clock set back cannot stretch it. */
    fun leftMs(run: Run, now: Long): Long = (run.startedAt + run.mins * 60_000L - now).coerceIn(0L, run.mins * 60_000L)

    fun ranMs(run: Run, now: Long): Long = (now - run.startedAt).coerceIn(0L, run.mins * 60_000L)

    /** The state with a run whose time is up taken out, and that run (to be reported). */
    fun expire(state: State, now: Long): Result {
        val run = state.run ?: return Result(state)
        return if (leftMs(run, now) > 0) Result(state) else Result(State(null, remember(state.over, run.id)), run)
    }

    private fun remember(over: List<String>, id: String) = (over - id + id).takeLast(REMEMBER)
}
