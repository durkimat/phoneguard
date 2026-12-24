package io.github.durkimat.familychat

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates Family Chat from the project's GitHub releases, only when the parent asks (Admin, Check for updates). The download is
 * checked against the release's sha256, and Android itself refuses an update signed with a different key.
 */
object Updater {
    /** What the install is doing, for the admin screen; empty when there is nothing to say. */
    @Volatile var problem = ""

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000; readTimeout = 30_000
        setRequestProperty("User-Agent", "FamilyChat")
        if (responseCode != 200) throw java.io.IOException("The download server answered $responseCode.")
    }

    /** The newest release there is, or null if none was found. Phone Guard's releases share the list, so several pages may be read. */
    fun latest(): Releases.Release? {
        for (page in 1..5) {
            val json = open("https://api.github.com/repos/durkimat/phoneguard/releases?per_page=100&page=$page").inputStream.bufferedReader().use { it.readText() }
            Releases.newest(json)?.let { return it }
            if (org.json.JSONArray(json).length() < 100) break
        }
        return null
    }

    /** Downloads, checks and hands [r] to Android, which asks the person to confirm. Throws with a readable reason. */
    fun install(c: Context, r: Releases.Release) {
        problem = ""
        val file = File(c.cacheDir, "update.apk")
        try {
            val wanted = open(r.sha256).inputStream.bufferedReader().use { it.readText() }.trim().substringBefore(' ').lowercase()
            val digest = MessageDigest.getInstance("SHA-256")
            open(r.apk).inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n); out.write(buf, 0, n) }
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != wanted) throw java.io.IOException("The download was damaged. Try again.")
            val installer = c.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(c.packageName) }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; session.fsync(out) }
                val done = PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                session.commit(done.intentSender)
            }
        } finally { file.delete() }
    }
}

/** Android's answer about an install: usually "ask the person first". */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Unit // the person said no
            else -> {
                Updater.problem = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android refused the update."
                android.widget.Toast.makeText(c, "Update failed: ${Updater.problem}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
