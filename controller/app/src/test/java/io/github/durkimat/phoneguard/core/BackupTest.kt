package io.github.durkimat.phoneguard.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    // a throwaway pair made with WebCrypto, in the same form the companion makes them (family.js ensureBackupKey)
    private val pub = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEJZwgzM2x8kIcjVDSFY6JK25Ke6sgSu13PeRLLEERC7ih6byA7lVvkgg56XMvhg6Otu/Oq1ZebVt4L67N6mPK0A=="
    private val priv = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQge47WBzr+/I9I6ZLGJq6c+En4dBNJcgig1fGaVlwtHGehRANCAAQlnCDMzbHyQhyNUNIVjokrbkp7qyBK7Xc95EssQRELuKHpvIDuVW+SCDnpcy+GDo62786rVl5tW3gvrs3qY8rQ"

    @Test fun encryptsToTheFamilyKeyAndBack() {
        val plain = """{"v":1,"texts":[{"a":"07700900123","b":"héllo 👋","d":1}]}""".toByteArray()
        val (head, bytes) = BackupCrypto.encrypt(pub, "phone1", plain)
        assertFalse(String(bytes).contains("07700900123"))
        assertArrayEquals(plain, BackupCrypto.decrypt(BackupCrypto.privateKey(priv), head, "phone1", bytes))
        assertThrows(Exception::class.java) { BackupCrypto.decrypt(BackupCrypto.privateKey(priv), head, "phone2", bytes) }
        bytes[0] = (bytes[0] + 1).toByte()
        assertThrows(Exception::class.java) { BackupCrypto.decrypt(BackupCrypto.privateKey(priv), head, "phone1", bytes) }
    }

    @Test fun onlyMissingContactsAreAdded() {
        val saved = listOf(BackupData.contact("Sam", listOf("07700 900123")), BackupData.contact("Alex", listOf("07700900999")), BackupData.contact("Note", emptyList()), BackupData.contact("", listOf("1")))
        val have = listOf("sam" to listOf("+447700900123"), "Alex" to listOf("07700900000"), "Note" to emptyList<String>())
        assertEquals(listOf("Alex"), BackupData.newContacts(saved, have).map { it.getString("n") })
    }

    @Test fun aTextIsNeverDoubled() {
        val have = listOf(BackupData.text("+447700900123", "Hi", 1_000_000, false))
        val more = listOf(BackupData.text("07700900123", "Hi", 1_030_000, false), BackupData.text("07700900123", "Hi", 1_000_000, true), BackupData.text("07700900123", "Hi", 9_000_000, false), BackupData.text("07700900123", "Hi", 9_000_500, false))
        assertEquals(listOf(1_000_000L to true, 9_000_000L to false), BackupData.newTexts(more, have).map { it.getLong("d") to it.getBoolean("m") })
    }

    @Test fun groupTextsKeepTheirPeople() {
        val t = BackupData.text("1", "x", 5, true, true, "group:1,2", listOf("1", "2"))
        assertEquals("group:1,2", t.getString("g")); assertTrue(t.getBoolean("f")); assertEquals(2, t.getJSONArray("who").length())
    }

    @Test fun callsMatchOnNumberAndSecond() {
        val saved = listOf(JSONObject().put("n", "07700900123").put("t", 5000L), JSONObject().put("n", "07700900123").put("t", 9000L))
        assertEquals(listOf(9000L), BackupData.newCalls(saved, listOf("+447700900123" to 5400L)).map { it.getLong("t") })
    }

    @Test fun choicesKeepTheirTypesAndPrivateMarksStayOut() {
        val all = mapOf<String, Any?>("theme" to "dark", "predictive" to false, "snake_best" to 12, "opt_band" to "x", "sent" to "[...]", "gone" to setOf("a"), "calm_guard_started" to 1L)
        val out = BackupData.prefs(all, BackupData::isChoice)
        assertEquals(listOf("opt_band", "predictive", "snake_best", "theme"), out.keys().asSequence().toList().sorted())
        assertEquals(false, BackupData.value(out.getJSONArray("predictive"))); assertEquals(12, BackupData.value(out.getJSONArray("snake_best")))
        assertNull(BackupData.value(org.json.JSONArray().put("z")))
    }

    @Test fun onceADayOnWifiOrWhenAsked() {
        val day = 86_400_000L; val now = 100 * day
        assertTrue(BackupData.due(now, now - day, 0, 0, 0, true))
        assertFalse(BackupData.due(now, now - day, 0, 0, 0, false))                  // mobile data
        assertFalse(BackupData.due(now, now - day / 2, 0, 0, 0, true))               // done today
        assertFalse(BackupData.due(now, now - day, now - 60_000, 0, 0, true))        // just tried
        assertTrue(BackupData.due(now, now - 1000, now - 120_000, 7, 6, false))      // asked for
        assertFalse(BackupData.due(now, now - 1000, now - 120_000, 7, 7, false))
    }
}
