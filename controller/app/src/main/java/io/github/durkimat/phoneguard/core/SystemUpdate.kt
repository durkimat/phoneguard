package io.github.durkimat.phoneguard.core

import org.json.JSONArray
import org.json.JSONObject

/** An update of the phone's system image, as the companion sends it (docs/system-updates.md). Pure: no Android. */
data class SystemJob(
    val id: String, val url: String, val size: Long, val sha256: String, val payloadOffset: Long, val payloadSize: Long,
    val headers: List<String>, val build: Long, val device: String, val vendor: String,
) {
    companion object {
        const val URL_PREFIX = "https://github.com/durkimat/phoneguard/releases/download/image-"

        fun parse(json: String): SystemJob? = try {
            val o = JSONObject(json)
            val h = o.optJSONArray("headers") ?: JSONArray()
            SystemJob(o.getString("id"), o.getString("url"), o.getLong("size"), o.getString("sha256"), o.getLong("payloadOffset"), o.getLong("payloadSize"),
                (0 until h.length()).map { h.getString(it) }, o.getLong("build"), o.getString("device"), o.getString("vendor"))
        } catch (_: Exception) { null }
    }
}

/** What this phone is running. [build] is ro.build.date.utc (seconds). */
data class SystemInfo(val build: Long, val securityPatch: String, val device: String, val vendor: String)

/** Where an update has got to; sent to the companion in the sync state. */
data class SystemStatus(val id: String, val build: Long, val state: String, val pct: Int = -1, val detail: String = "", val at: Long = 0) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("build", build).put("state", state).put("pct", pct).put("detail", detail).put("at", at)

    companion object {
        const val DOWNLOADING = "downloading"; const val WAITING = "waiting"; const val INSTALLING = "installing"
        const val RESTART = "restart"; const val DONE = "done"; const val FAILED = "failed"

        fun parse(json: String?): SystemStatus? = try {
            val o = JSONObject(json!!)
            SystemStatus(o.getString("id"), o.getLong("build"), o.getString("state"), o.optInt("pct", -1), o.optString("detail"), o.optLong("at"))
        } catch (_: Exception) { null }
    }
}

object SystemUpdate {
    const val MIN_BATTERY = 50
    const val MIN_BATTERY_CHARGING = 25
    const val SPARE_BYTES = 3L * 1024 * 1024 * 1024 // Android's own working space while it installs and merges

    /** Why this job is not for this phone (null when it is). Android checks the signature and refuses older builds itself; this is the polite check. */
    fun refusal(job: SystemJob, phone: SystemInfo): String? = when {
        !job.url.startsWith(SystemJob.URL_PREFIX) -> "not a Phone Guard download address"
        job.device != phone.device -> "made for another phone model"
        job.vendor != phone.vendor -> "made for a different maker's software version"
        job.build <= phone.build -> "the phone already has this or a newer system"
        job.headers.size != 4 || job.size <= 0 || job.payloadOffset <= 0 || job.payloadSize <= 0 || job.payloadOffset + job.payloadSize > job.size -> "the update description is incomplete"
        job.sha256.length != 64 -> "the update has no checksum"
        else -> null
    }

    /** Why it should wait for now (null: go). [stillToFetch] is what is left of the download. */
    fun whyWait(wifi: Boolean, battery: Int, charging: Boolean, freeBytes: Long, stillToFetch: Long): String? = when {
        stillToFetch > 0 && !wifi -> "waiting for Wi-Fi"
        battery < (if (charging) MIN_BATTERY_CHARGING else MIN_BATTERY) -> "waiting for more battery ($battery%)"
        freeBytes < stillToFetch + SPARE_BYTES -> "not enough free space on the phone"
        else -> null
    }

    /** What became of a restart that was meant to start the new system. */
    fun afterRestart(waiting: SystemStatus, runningBuild: Long, now: Long): SystemStatus =
        if (runningBuild == waiting.build) waiting.copy(state = SystemStatus.DONE, pct = -1, detail = "", at = now)
        else waiting.copy(state = SystemStatus.FAILED, pct = -1, detail = "the new system did not start, so the phone went back to the old one", at = now)

    /** A restart is wanted: only when nobody is using the phone. */
    fun idleEnough(screenOn: Boolean, inCall: Boolean, screenOffForMs: Long): Boolean = !screenOn && !inCall && screenOffForMs >= 2 * 60_000L
}
