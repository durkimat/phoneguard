package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUpdateTest {
    private val phone = SystemInfo(1000, "2026-11-01", "tdgsi_arm64_ab", "Qin/v:12/x")
    private val json = """{"id":"c1","kind":"sysupdate","url":"https://github.com/durkimat/phoneguard/releases/download/image-1/u.zip","size":1000,
        "sha256":"${"a".repeat(64)}","payloadOffset":100,"payloadSize":800,"headers":["FILE_HASH=a","FILE_SIZE=800","METADATA_HASH=b","METADATA_SIZE=5"],
        "build":2000,"device":"tdgsi_arm64_ab","vendor":"Qin/v:12/x"}"""
    private val job = SystemJob.parse(json)!!

    @Test fun aGoodJobIsAccepted() { assertNull(SystemUpdate.refusal(job, phone)); assertEquals(4, job.headers.size) }

    @Test fun wrongThingsAreRefused() {
        assertNotNull(SystemUpdate.refusal(job.copy(url = "https://example.com/u.zip"), phone))
        assertNotNull(SystemUpdate.refusal(job.copy(device = "other"), phone))
        assertNotNull(SystemUpdate.refusal(job.copy(vendor = "other"), phone))
        assertNotNull(SystemUpdate.refusal(job.copy(build = 1000), phone))
        assertNotNull(SystemUpdate.refusal(job.copy(headers = job.headers.drop(1)), phone))
        assertNotNull(SystemUpdate.refusal(job.copy(payloadOffset = 500), phone))
        assertNull(SystemJob.parse("{}"))
    }

    @Test fun waitsForWifiBatteryAndSpace() {
        val plenty = 10L shl 30
        assertNull(SystemUpdate.whyWait(true, 80, false, plenty, 1000))
        assertNotNull(SystemUpdate.whyWait(false, 80, false, plenty, 1000))
        assertNull(SystemUpdate.whyWait(false, 80, false, plenty, 0)) // already downloaded: Wi-Fi no longer needed
        assertNotNull(SystemUpdate.whyWait(true, 40, false, plenty, 1000))
        assertNull(SystemUpdate.whyWait(true, 40, true, plenty, 1000))
        assertNotNull(SystemUpdate.whyWait(true, 80, false, 1L shl 30, 1000))
    }

    @Test fun afterARestartItIsEitherDoneOrItWentBack() {
        val w = SystemStatus("c1", 2000, SystemStatus.RESTART, at = 5)
        assertEquals(SystemStatus.DONE, SystemUpdate.afterRestart(w, 2000, 9).state)
        val back = SystemUpdate.afterRestart(w, 1000, 9)
        assertEquals(SystemStatus.FAILED, back.state); assertTrue(back.detail.contains("went back"))
        assertEquals(w, SystemStatus.parse(w.toJson().toString()))
    }

    @Test fun restartsOnlyWhenNobodyIsUsingIt() {
        assertTrue(SystemUpdate.idleEnough(false, false, 3 * 60_000))
        assertTrue(!SystemUpdate.idleEnough(true, false, 3 * 60_000) && !SystemUpdate.idleEnough(false, true, 3 * 60_000) && !SystemUpdate.idleEnough(false, false, 30_000))
    }
}
