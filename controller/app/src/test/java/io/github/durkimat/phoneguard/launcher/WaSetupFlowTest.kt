package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** The WhatsApp setup screens (SIM method), walked by key. */
class WaSetupFlowTest {
    private fun phone() = LauncherModel(listOf(MenuItem("m", "Messages"), MenuItem(SETTINGS_PKG, "Settings")), contactsApp = "c", messagesApp = "m", dialerApp = "d")
    private fun LauncherModel.key(k: Key, d: Int = -1) = onKey(k, d, 0L)

    private fun LauncherModel.pick(label: String) { var n = 0; while (rows.getOrNull(selected) != label) { key(Key.DOWN); assertTrue("no row $label in $rows", ++n <= rows.size) }; key(Key.OK) }
    private fun LauncherModel.toWhatsAppSettings() { key(Key.OK); pick("Messages"); pick("WhatsApp"); pick("WhatsApp options"); assertEquals(Screen.WASET, screen) } // Menu > Messages > WhatsApp > WhatsApp options

    @Test fun setupIsOnlyOfferedWhenAllowedThenStartsLinksAndEnds() {
        val m = phone(); m.edition = "family"; m.waEnabled = true; m.toWhatsAppSettings()
        assertEquals(listOf("Link account"), m.rows)
        m.waSetupAvail = true
        assertEquals(listOf("Set up WhatsApp", "Link account"), m.rows)
        m.key(Key.OK); assertEquals(Screen.WASETUP, m.screen); assertEquals(listOf("Start setup (30 minutes)"), m.rows)
        assertTrue(m.key(Key.OK) is Action.SetupStart)
        m.waSetupActive = true; m.waSimNumber = "+44 7832 809521"
        assertEquals(listOf("1. WhatsApp is not installed yet", "2. Link this phone to it", "3. Done"), m.rows)
        m.key(Key.OK); assertEquals(Screen.WASETUP, m.screen)                       // not installed: nothing opens, a message says what to do
        assertEquals("WhatsApp", m.popup?.title); m.key(Key.OK); assertNull(m.popup)
        m.waOfficial = true; assertTrue(m.key(Key.OK) is Action.SetupOpenOfficial)
        m.key(Key.DOWN); m.key(Key.OK); assertEquals(Screen.WAPAIR, m.screen); assertEquals("447832809521", m.waPairNumber)   // the number is prefilled
    }

    @Test fun doneEndsTheWindow() {
        val m = phone(); m.edition = "family"; m.waSetupAvail = true; m.waSetupActive = true; m.toWhatsAppSettings(); m.key(Key.OK); m.key(Key.DOWN); m.key(Key.DOWN)
        assertTrue(m.key(Key.OK) is Action.SetupEnd)
    }

    @Test fun removeWalksUnlinkDeleteAccountUninstall() {
        val m = phone(); m.edition = "family"; m.waEnabled = true; m.waLinked = true; m.waSim = true; m.waOfficial = true; m.toWhatsAppSettings()
        m.pick("Remove WhatsApp..."); assertEquals(Screen.WAREMOVE, m.screen)
        assertTrue(m.key(Key.OK) is Action.UnlinkWa)
        m.key(Key.DOWN); assertTrue(m.key(Key.OK) is Action.Redraw)                              // delete account needs a running setup window
        m.waSetupActive = true; m.key(Key.OK); assertTrue(m.popup != null)             // the instructions stay until read
        assertTrue(m.key(Key.OK) is Action.SetupOpenOfficial)
        m.key(Key.DOWN); assertTrue(m.key(Key.OK) is Action.UninstallOfficial)
    }

    @Test fun setUpRowLeadsTheMessagesWhatsAppList() {
        val m = LauncherModel(listOf(MenuItem("m", "Messages"), MenuItem(SETTINGS_PKG, "Settings")), contactsApp = "c", messagesApp = "m", dialerApp = "d"); m.waEnabled = true; m.waSetupAvail = true
        m.key(Key.OK); m.pick("Messages"); m.pick("WhatsApp"); assertEquals(Screen.WHATSAPP, m.screen)
        assertEquals(listOf("Set up WhatsApp", "Link account", "WhatsApp options"), m.rows); m.key(Key.OK); assertEquals(Screen.WASETUP, m.screen)
    }
}
