package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ImageAppsTest {
    private val cmd = AppCmd("1", "appupdate", "com.android.webview", "Web view 159", "https://example.org/w.apk", "a".repeat(64), 10)

    @Test fun onlyTheListedAppsOverHttpsWithAChecksum() {
        assertNull(ImageApps.refusal(cmd))
        assertNotNull(ImageApps.refusal(cmd.copy(pkg = "com.evil.app")))
        assertNotNull(ImageApps.refusal(cmd.copy(pkg = "io.github.durkimat.phoneguard")))
        assertNotNull(ImageApps.refusal(cmd.copy(url = "http://example.org/w.apk")))
        assertNotNull(ImageApps.refusal(cmd.copy(sha256 = "")))
        assertNotNull(ImageApps.refusal(cmd.copy(kind = "install")))
    }

    @Test fun theFileMustBeThatAppAndNewer() {
        assertNull(ImageApps.fileRefusal(cmd, cmd.pkg, 11, 10))
        assertEquals("the file is not an app", ImageApps.fileRefusal(cmd, null, 0, 10))
        assertEquals("the file is a different app", ImageApps.fileRefusal(cmd, "com.google.android.gms", 11, 10))
        assertNotNull(ImageApps.fileRefusal(cmd, cmd.pkg, 10, 10))
        assertNotNull(ImageApps.fileRefusal(cmd, cmd.pkg, 9, 10))
    }
}
