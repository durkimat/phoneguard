package io.github.durkimat.phoneguard.core

/**
 * Map pictures kept on the phone. OpenStreetMap's rules ask that a picture already fetched is used again for a week rather than asked for once more,
 * and forbid fetching ahead: only what has been looked at is kept. Pure, tested without a phone.
 */
object TileKeep {
    const val DAYS = 7
    const val KEEP_MS = DAYS * 24L * 3600 * 1000
    /** At most this many kept (about 10 MB). */
    const val MAX_FILES = 600

    data class Kept(val name: String, val savedAt: Long)

    /** A picture saved a week ago or more is not used; nor one dated well in the future (the clock was moved). */
    fun usable(savedAt: Long, now: Long): Boolean = now - savedAt in -3_600_000L until KEEP_MS

    /** What to remove: the out of date, then the oldest beyond [MAX_FILES]. */
    fun toDelete(kept: List<Kept>, now: Long): List<String> {
        val (good, old) = kept.partition { usable(it.savedAt, now) }
        return old.map { it.name } + good.sortedByDescending { it.savedAt }.drop(MAX_FILES).map { it.name }
    }
}
