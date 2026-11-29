package io.github.durkimat.phoneguard.music

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Where a picture for what is playing comes from, with nothing from Android in it. **Spotify shows Spotify's own cover**, left as
 * it is. The radio shows the song's cover from the open lookup (MusicBrainz names the record, the Cover Art Archive has its
 * picture), and failing that the station's logo.
 */
object ArtRules {
    data class Song(val artist: String, val title: String)

    /** What a request says is asking: a generic name that says nothing about whose it is... */
    const val AGENT = "KeypadPhoneArtwork/1.0"
    /** ...except to MusicBrainz, which asks for a way to reach the maintainers: the project's page (the owner's choice, 2026-11-29). */
    const val MUSICBRAINZ_AGENT = "$AGENT ( https://github.com/durkimat/phoneguard )"

    fun agentFor(url: String): String = if (url.startsWith("https://musicbrainz.org/")) MUSICBRAINZ_AGENT else AGENT

    /** The artist and song a radio is playing, or null when what it says is not clearly a song (a programme, a slogan, only the station's name). */
    fun radioSong(title: String, artist: String, station: String): Song? {
        var a = artist.trim(); var t = title.trim()
        if (a.isEmpty()) { // one line of text from the stream: only "Artist - Title" counts
            val parts = t.split(" - ")
            if (parts.size != 2) return null
            a = parts[0].trim(); t = parts[1].trim()
        }
        a = clean(a); t = clean(t)
        if (a.length < 2 || t.isEmpty()) return null
        if (a.equals(station, true) || t.equals(station, true)) return null
        val all = "$a $t".lowercase()
        if (listOf("http", "www.", ".com", ".co.uk", "advert", "news at", "on air", "breakfast show", "drivetime").any { it in all }) return null
        return Song(a, t)
    }

    /** A name as a record would have it: without "(Radio Edit)", "[Remastered]", or who is featured. */
    fun clean(s: String): String = s.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").replace(Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s.*$"), "").trim()

    private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** The search for the official records a song is on, leaving out live recordings and compilations. */
    fun searchUrl(song: Song): String = "https://musicbrainz.org/ws/2/recording/?fmt=json&limit=25&query=" + URLEncoder.encode(
        "recording:${quoted(song.title)} AND artist:${quoted(song.artist)} AND status:official AND primarytype:(album OR single OR ep) AND NOT secondarytype:(live OR compilation)", "UTF-8")

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /**
     * The record ids worth asking for a cover, best first. Collections by various artists and other special kinds of release come
     * last; then an album before a single; then the record the answer names most often (the song's own album has many pressings,
     * a promotional disc has one); then the earliest.
     */
    fun records(searchAnswer: String): List<String> {
        data class Found(val id: String, var special: Boolean, val kind: Int, var date: String, var times: Int)
        val found = LinkedHashMap<String, Found>()
        for (r in JSONObject(searchAnswer).optJSONArray("recordings").objects()) {
            if (r.optInt("score") < 90) continue
            for (release in r.optJSONArray("releases").objects()) {
                if (release.has("status") && release.optString("status") != "Official") continue
                val group = release.optJSONObject("release-group") ?: continue
                val id = group.optString("id").takeIf { it.matches(Regex("[0-9a-f-]{36}")) } ?: continue
                val kind = when (group.optString("primary-type")) { "Album" -> 0; "EP" -> 1; "Single" -> 2; else -> 3 }
                val various = release.optJSONArray("artist-credit").objects().any { it.optString("name").equals("Various Artists", true) }
                val special = various || (group.optJSONArray("secondary-types")?.length() ?: 0) > 0
                val date = release.optString("date").ifEmpty { "9999" }
                val was = found[id]
                if (was == null) found[id] = Found(id, special, kind, date, 1)
                else { was.times++; was.special = was.special || special; if (date < was.date) was.date = date }
            }
        }
        return found.values.sortedWith(compareBy<Found>({ it.special }, { it.kind }, { -it.times }, { it.date })).map { it.id }.take(MOST_RECORDS)
    }

    fun coverUrl(record: String) = "https://coverartarchive.org/release-group/$record/front-250"

    /** The picture of an account player's record nearest [want] pixels wide that is at least that wide, else the widest. */
    fun spotifyImage(images: JSONArray?, want: Int = 300): String {
        val all = images.objects().filter { it.optString("url").startsWith("https://") }
        val big = all.filter { it.optInt("width") >= want }.minByOrNull { it.optInt("width") }
        return (big ?: all.maxByOrNull { it.optInt("width") })?.optString("url").orEmpty()
    }

    /** The first usable logo address in the station directory's answer. */
    fun logo(stationsAnswer: String): String = JSONArray(stationsAnswer).objects()
        .map { it.optString("favicon").trim().replaceFirst("http://", "https://") }.firstOrNull { it.startsWith("https://") && !it.substringBefore('?').endsWith(".svg", true) }.orEmpty()

    const val MOST_RECORDS = 4
}
