package io.github.durkimat.phoneguard.core

/** One song file on the phone. [folders] are the folders below Music it sits in (empty: straight in Music). */
data class Track(val id: Long, val title: String, val artist: String, val album: String, val folders: List<String> = emptyList(), val file: String = "", val number: Int = 0, val durationMs: Long = 0, val size: Long = 0,
    /** A song still on a server at home: where to stream it from. Empty for a file on the phone. */
    val url: String = "")

/**
 * The songs copied to the phone, grouped the ways the keypad screens offer them. Pure, so it is unit tested: the reading of the
 * files is in [io.github.durkimat.phoneguard.music.LocalMusic].
 */
class MusicLibrary(val tracks: List<Track> = emptyList()) {
    enum class Kind { ARTISTS, ALBUMS, PLAYLISTS }

    private val byName = String.CASE_INSENSITIVE_ORDER
    private val inAlbumOrder = compareBy<Track, String>(byName) { it.album }.thenBy { it.number }.thenBy(byName) { it.title }

    val allSongs: List<Track> by lazy { tracks.sortedWith(compareBy<Track, String>(byName) { it.title }.thenBy(byName) { it.artist }) }
    private val artists by lazy { group(tracks, { it.artist }, inAlbumOrder) }
    private val albums by lazy { group(tracks, { it.album }, compareBy<Track> { it.number }.thenBy(byName) { it.title }) }
    /** A folder under Music is a playlist, played in file-name order. */
    private val playlists by lazy { group(tracks.filter { it.folders.isNotEmpty() }, { it.folders.joinToString("/") }, compareBy<Track, String>(byName) { it.file }) }

    private fun group(of: List<Track>, key: (Track) -> String, order: Comparator<Track>): List<Pair<String, List<Track>>> =
        of.groupBy { key(it).lowercase() }.values.map { key(it.first()) to it.sortedWith(order) }.sortedWith(compareBy(byName) { it.first })

    private fun groups(kind: Kind) = when (kind) { Kind.ARTISTS -> artists; Kind.ALBUMS -> albums; Kind.PLAYLISTS -> playlists }
    fun names(kind: Kind): List<String> = groups(kind).map { it.first }
    fun songs(kind: Kind, name: String): List<Track> = groups(kind).firstOrNull { it.first.equals(name, true) }?.second ?: emptyList()

    companion object {
        const val UNKNOWN_ARTIST = "Unknown artist"
        const val UNKNOWN_ALBUM = "Unknown album"
        private val leadingNumber = Regex("^\\s*(\\d{1,3})\\s*[-._)]\\s*|^\\s*(0\\d)\\s+")

        private fun missing(s: String?) = s.isNullOrBlank() || s.equals("<unknown>", true)

        /**
         * A track from what the phone's index knows about a file, filling the gaps from the file and folder names:
         * Music/Artist/Album/02 - Title.mp3 gives all three, as does "Artist - Title.mp3".
         * [relativePath] is the folder as the index gives it ("Music/Artist/Album/").
         */
        fun track(id: Long, relativePath: String, fileName: String, title: String?, artist: String?, album: String?, number: Int = 0, durationMs: Long = 0, size: Long = 0): Track {
            val folders = relativePath.split('/').filter { it.isNotBlank() }.drop(1)
            val stem = fileName.substringBeforeLast('.').ifBlank { fileName }
            val bare = leadingNumber.replaceFirst(stem, "").ifBlank { stem }
            // the index gives the folder's name as the album of an untagged file ("Music" for one straight in Music): that is not a tag
            val taggedAlbum = album?.takeUnless { missing(it) || it == folders.lastOrNull() || (it.equals("Music", true) && folders.isEmpty()) }
            val tagged = !missing(artist) || taggedAlbum != null
            // and the file name as its title
            val realTitle = title?.takeUnless { missing(it) || (!tagged && (it == stem || it == fileName)) }
            val split = bare.split(" - ", limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() && it[1].isNotBlank() }
            val byArtist = artist?.takeUnless { missing(it) } ?: if (folders.size >= 2) folders[folders.size - 2] else split?.get(0)?.trim() ?: UNKNOWN_ARTIST
            val onAlbum = taggedAlbum ?: folders.lastOrNull() ?: UNKNOWN_ALBUM
            val named = realTitle ?: split?.get(1)?.trim()?.takeIf { missing(artist) && folders.size < 2 } ?: bare
            val track = if (number > 0) number % 1000 else leadingNumber.find(stem)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() } ?: 0
            return Track(id, named, byArtist, onAlbum, folders, fileName, track, durationMs, size)
        }

        /** The row to go to for the next ([dir] 1) or previous (-1) first letter, wrapping round. */
        fun jump(names: List<String>, from: Int, dir: Int): Int {
            if (names.isEmpty()) return 0
            fun letter(i: Int) = names[i].firstOrNull()?.lowercaseChar()
            val firsts = names.indices.filter { it == 0 || letter(it) != letter(it - 1) }
            return if (dir > 0) firsts.firstOrNull { it > from } ?: 0 else firsts.lastOrNull { it < from } ?: firsts.last()
        }

        /** "3.2 GB", "740 MB". */
        fun size(bytes: Long): String = if (bytes >= 1_000_000_000L) String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"

        fun summary(songs: Int, freeBytes: Long): String = (if (songs == 1) "1 song" else "$songs songs") + (if (freeBytes >= 0) ", " + size(freeBytes) + " free" else "")
    }
}
