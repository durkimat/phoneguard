package io.github.durkimat.phoneguard

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import io.github.durkimat.phoneguard.core.ImageApps
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Which of the image's own apps ([ImageApps]) this phone has: version and signer, so the companion offers only updates that can install. */
object ImageAppState {
    fun info(c: Context, pkg: String): PackageInfo? = try {
        // a hidden app looks uninstalled to a plain lookup
        c.packageManager.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.GET_SIGNING_CERTIFICATES)
            .takeIf { it.applicationInfo?.let { a -> (a.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED) != 0 } == true }
    } catch (_: Exception) { null }

    private fun signer(p: PackageInfo): String? = p.signingInfo?.apkContentsSigners?.singleOrNull()
        ?.let { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }

    /** For the sync state: [{pkg, c: version code, v: version name, s: signer}]. */
    fun state(c: Context): JSONArray {
        val out = JSONArray()
        for (pkg in ImageApps.PACKAGES) {
            val p = info(c, pkg) ?: continue
            val s = signer(p) ?: continue
            out.put(JSONObject().put("pkg", pkg).put("c", p.longVersionCode).put("v", p.versionName.orEmpty().take(40)).put("s", s))
        }
        return out
    }
}
