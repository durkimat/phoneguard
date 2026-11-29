package io.github.durkimat.phoneguard.calm

/** A heading of the cross menu and which of its entries sit under it. */
data class CrossGroup(val name: String, val icon: String, val entries: List<Int>)

/**
 * The cross menu's headings, as in the agreed prototype. Under each are the places themselves, taken from the menus behind the
 * main menu (whatever the mode allows), so that nothing needs a second menu to reach.
 */
object CrossGroups {
    const val TALK = 0
    const val MEDIA = 1
    const val DAY = 2
    const val EXTRAS = 3
    const val PHONE = 4
    private val names = listOf("Talk" to "messages", "Media" to "music", "Day" to "calendar", "Extras" to "apps", "Phone" to "settings")

    /** [headings] is each entry's heading, in order. A heading with nothing under it is left out. */
    fun of(headings: List<Int>): List<CrossGroup> {
        val by = headings.indices.groupBy { headings[it] }
        return names.indices.mapNotNull { g -> by[g]?.let { CrossGroup(names[g].first, names[g].second, it) } }
    }
}
