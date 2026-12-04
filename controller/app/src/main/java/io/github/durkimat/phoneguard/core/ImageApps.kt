package io.github.durkimat.phoneguard.core

/**
 * The apps that come inside the phone's image and that a parent may bring up to date from the companion: the web view, the location services and the keyboard.
 * Only these, only a newer version of what is already installed, and Android itself refuses one signed by anyone but the maker of the installed copy.
 */
object ImageApps {
    val PACKAGES = listOf("com.android.webview", "com.google.android.gms", "io.github.sspanak.tt9")
    private val SHA256 = Regex("[0-9a-fA-F]{64}")

    /** Null when this command may be run, else why not (shown to the parent as the job's "failed" result). */
    fun refusal(cmd: AppCmd): String? = when {
        cmd.kind != "appupdate" -> "not an app update"
        cmd.pkg !in PACKAGES -> "this phone does not update that app from here"
        !cmd.url.startsWith("https://") -> "address is not https"
        !SHA256.matches(cmd.sha256) -> "checksum is missing"
        else -> null
    }

    /** What to make of the downloaded file: null to install it, else why not. [archivePkg] and [archiveCode] are read from the file itself. */
    fun fileRefusal(cmd: AppCmd, archivePkg: String?, archiveCode: Long, installedCode: Long): String? = when {
        archivePkg == null -> "the file is not an app"
        archivePkg != cmd.pkg -> "the file is a different app"
        archiveCode <= installedCode -> "the file is not newer than what is installed"
        else -> null
    }
}
