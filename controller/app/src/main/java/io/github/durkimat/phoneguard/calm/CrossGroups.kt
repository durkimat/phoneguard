package io.github.durkimat.phoneguard.calm

import io.github.durkimat.phoneguard.launcher.*

/** The cross menu's groups: the main menu's own entries (whatever the mode allows), sorted under a few headings. */
data class CrossGroup(val name: String, val icon: String, val entries: List<Int>)

object CrossGroups {
    private val names = listOf("Talk" to "messages", "Media" to "music", "Day" to "calendar", "Extras" to "apps", "Phone" to "settings")

    /** [icons] is each menu entry's icon name, in menu order. A heading with nothing under it is left out. */
    fun of(icons: List<String>): List<CrossGroup> {
        val by = icons.indices.groupBy { i ->
            when (icons[i]) {
                "calls", "messages", "contacts", "chat" -> 0
                "music", "camera" -> 1
                "calendar", "alarm", "notes", "weather", "mail" -> 2
                "settings" -> 4
                else -> 3
            }
        }
        return names.indices.mapNotNull { g -> by[g]?.let { CrossGroup(names[g].first, names[g].second, it) } }
    }
}
