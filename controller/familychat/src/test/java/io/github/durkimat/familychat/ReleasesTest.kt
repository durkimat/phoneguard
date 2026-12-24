package io.github.durkimat.familychat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleasesTest {
    private fun release(tag: String, version: String, base: String = Releases.DOWNLOADS, draft: Boolean = false) =
        """{"tag_name":"$tag","draft":$draft,"assets":[
           {"name":"familychat-$version.apk","browser_download_url":"$base$tag/familychat-$version.apk"},
           {"name":"familychat-$version.apk.sha256","browser_download_url":"$base$tag/familychat-$version.apk.sha256"}]}"""

    @Test fun candidatesSortBelowTheirRelease() {
        assert(Releases.code("1.0.0-rc8") > Releases.code("1.0.0-rc7"))
        assert(Releases.code("1.0.0") > Releases.code("1.0.0-rc8"))
        assert(Releases.code("1.0.1-rc1") > Releases.code("1.0.0"))
    }

    @Test fun takesTheNewestFamilyChatReleaseAndIgnoresPhoneGuard() {
        val json = "[" + listOf(
            """{"tag_name":"v9.9.9","draft":false,"assets":[]}""",
            release("familychat-v1.0.0-rc6", "1.0.0-rc6"),
            release("familychat-v1.0.0-rc8", "1.0.0-rc8"),
            release("familychat-v2.0.0", "2.0.0", draft = true),
        ).joinToString(",") + "]"
        assertEquals("1.0.0-rc8", Releases.newest(json)?.version)
    }

    @Test fun refusesFilesFromElsewhere() {
        assertNull(Releases.newest("[" + release("familychat-v1.0.0", "1.0.0", base = "https://example.com/") + "]"))
    }
}
