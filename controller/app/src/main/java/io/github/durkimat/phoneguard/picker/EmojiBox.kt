package io.github.durkimat.phoneguard.picker

import io.github.durkimat.phoneguard.launcher.Key

/**
 * The emoji box over the top half of the write screen: one group at a time, the message staying in view below. The D-pad (or 2 4 6 8)
 * moves, * and # change group. Adding, deleting and closing belong to the write screen. The groups are as they were when the box
 * opened, so "Recent" changes its order only the next time.
 */
class EmojiBox(groups: List<PickGroup>) {
    companion object { const val COLS = 6; const val ROWS = 3 }

    val groups: List<PickGroup> = groups.filter { it.items.isNotEmpty() }.ifEmpty { listOf(PickGroup("Nothing here", emptyList())) }
    var groupIndex = 0
        private set
    var sel = 0
        private set
    /** The first row on show. */
    var top = 0
        private set
    val group: PickGroup get() = groups[groupIndex]
    val current: PickItem? get() = group.items.getOrNull(sel)

    /** Left and Right step in reading order, Up and Down by a row; nothing wraps, and a short last row takes its last emoji. */
    fun move(key: Key) {
        val n = group.items.size
        if (n == 0) return
        sel = when (key) {
            Key.LEFT -> (sel - 1).coerceAtLeast(0)
            Key.RIGHT -> (sel + 1).coerceAtMost(n - 1)
            Key.UP -> if (sel >= COLS) sel - COLS else sel
            Key.DOWN -> if (sel / COLS < (n - 1) / COLS) (sel + COLS).coerceAtMost(n - 1) else sel
            else -> sel
        }
        val row = sel / COLS
        if (row < top) top = row
        if (row >= top + ROWS) top = row - ROWS + 1
    }

    fun changeGroup(by: Int) { groupIndex = (groupIndex + by + groups.size) % groups.size; sel = 0; top = 0 }
}
