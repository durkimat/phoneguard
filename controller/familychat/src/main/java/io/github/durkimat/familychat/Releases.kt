package io.github.durkimat.familychat

import org.json.JSONArray

/** Reads GitHub's list of releases to find the newest Family Chat one. Pure, so it can be tested; [Updater] does the work. */
object Releases {
    data class Release(val version: String, val apk: String, val sha256: String)

    private const val TAG = "familychat-v"
    /** Downloads are only taken from the project's own release files. */
    const val DOWNLOADS = "https://github.com/durkimat/phoneguard/releases/download/"

    /** The same number build.gradle.kts gives a version: a release candidate sorts below its release. */
    fun code(version: String): Int {
        val rc = Regex("-rc([0-9]+)$").find(version)?.groupValues?.get(1)?.toIntOrNull()
        val p = version.substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
        return p[0] * 1000000 + p[1] * 10000 + p[2] * 100 + (rc ?: 99)
    }

    /** The newest Family Chat release on one page of the list, or null. Release candidates count; drafts do not. */
    fun newest(json: String): Release? {
        val list = JSONArray(json)
        return (0 until list.length()).mapNotNull { i ->
            val r = list.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (!tag.startsWith(TAG) || r.optBoolean("draft")) return@mapNotNull null
            val version = tag.removePrefix(TAG)
            val assets = r.optJSONArray("assets") ?: return@mapNotNull null
            val urls = (0 until assets.length()).map { assets.getJSONObject(it) }.associate { it.optString("name") to it.optString("browser_download_url") }
            val apk = urls["familychat-$version.apk"]
            val sum = urls["familychat-$version.apk.sha256"]
            if (apk == null || sum == null || !apk.startsWith(DOWNLOADS) || !sum.startsWith(DOWNLOADS)) null else Release(version, apk, sum)
        }.maxByOrNull { code(it.version) }
    }
}
