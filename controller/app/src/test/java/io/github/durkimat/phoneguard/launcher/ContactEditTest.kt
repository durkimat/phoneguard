package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactEditTest {
    private fun model() = LauncherModel(listOf(MenuItem("p.phone", "Phone")), contactsApp = "p.contacts")
    private fun people() = model().also {
        it.contacts = listOf(Contact("Alex", listOf("07700900001"), 1), Contact("Dad", listOf("07700900002"), 2, fixed = true), Contact("Kit", listOf("07700900003"), 3), Contact("Liz", listOf("07700900004"), 4), Contact("Mum", listOf("07700900005"), 5))
    }
    private fun open() = people().also { it.onKey(Key.SOFT_RIGHT) }

    @Test fun theLeftKeyInContactsStartsANewOne() {
        val m = open(); assertEquals("New" to "Back", m.softKeys)
        m.onKey(Key.SOFT_LEFT); assertEquals(Screen.FORM, m.screen); assertEquals("New contact", m.title)
        assertEquals(listOf("Name: -", "Number: -", "Other number: -"), m.rows)
        m.onKey(Key.SOFT_LEFT); assertEquals(Screen.FORM, m.screen)   // nothing to save yet
    }

    @Test fun aParentsFixedContactHasNoEditOrDelete() {
        val m = open(); m.onKey(Key.DOWN); m.onKey(Key.OK)
        assertEquals("Dad", m.title); assertEquals(listOf("Call 07700900002", "Message", "Speed dial"), m.rows)
    }

    @Test fun deletingAsksFirstAndThenDeletes() {
        val m = open(); m.onKey(Key.OK); assertEquals(listOf("Call 07700900001", "Message", "Edit", "Delete", "Speed dial"), m.rows)
        repeat(3) { m.onKey(Key.DOWN) }
        m.onKey(Key.OK); assertEquals(Screen.CONTACT, m.screen)   // the question, nothing deleted yet
    }

    @Test fun hashAndStarJumpByLetter() {
        val m = people().also { it.contacts = listOf(Contact("Alex", listOf("1")), Contact("Anna", listOf("2")), Contact("Kit", listOf("3")), Contact("Liz", listOf("4"))) }
        m.onKey(Key.SOFT_RIGHT)
        m.onKey(Key.POUND); assertEquals("Kit", m.rows[m.selected])
        m.onKey(Key.POUND); assertEquals("Liz", m.rows[m.selected])
        m.onKey(Key.POUND); assertEquals("Alex", m.rows[m.selected])   // round to the start
        m.onKey(Key.STAR); assertEquals("Liz", m.rows[m.selected])
        m.onKey(Key.STAR); assertEquals("Kit", m.rows[m.selected])
    }

    @Test fun anUnknownCallerCanBeSaved() {
        val m = people(); m.calls = listOf(CallEntry("+447700900999", "+447700900999", 3, 1), CallEntry("07700 900005", "Mum", 1, 2))
        m.onKey(Key.CALL); m.onKey(Key.CALL)
        assertEquals("Contacts" to "Back", m.softKeys)   // from the dialler the left key still goes to Contacts
        fun log() = LauncherModel(listOf(MenuItem(CALLLOG_PKG, "Call log")), contactsApp = "p.contacts").also { it.contacts = people().contacts; it.calls = m.calls; it.onKey(Key.OK); it.onKey(Key.OK); assertEquals(Screen.CALLLOG, it.screen) }
        val n = log()
        assertEquals("Options" to "Back", n.softKeys)
        n.onKey(Key.SOFT_LEFT); assertEquals(listOf("Call", "Save number", "Delete", "Delete all"), n.rows)
        n.onKey(Key.DOWN); n.onKey(Key.OK); assertEquals(Screen.FORM, n.screen); assertTrue(n.rows[1].contains("+447700900999"))
        val o = log(); o.onKey(Key.DOWN)
        o.onKey(Key.SOFT_LEFT); assertEquals(listOf("Call", "Delete", "Delete all"), o.rows)   // the same number written differently is Mum's
    }

    @Test fun aTextFromAStrangerOffersToSaveTheNumber() {
        val m = people(); m.convos = listOf(Convo("+447700900999", "+447700900999", listOf(Msg("hello", 1, false)), 0))
        m.openInbox(); m.onKey(Key.OK)
        assertEquals(Screen.CHAT, m.screen); assertEquals(listOf("Reply", "Save number"), m.rows.take(2)); assertEquals(2, m.selected)
        m.onKey(Key.OK); assertEquals(Screen.THREAD, m.screen)   // the message itself still opens
        m.onKey(Key.SOFT_RIGHT); assertEquals(Screen.CHAT, m.screen); assertEquals(2, m.selected)
        m.onKey(Key.UP); assertEquals("Save" to "Back", m.softKeys); m.onKey(Key.OK); assertEquals(Screen.FORM, m.screen)
    }

    @Test fun aTextCanBeDeletedAfterAsking() {
        val m = people(); m.convos = listOf(Convo("0222", "Mum", listOf(Msg("one", 1, false), Msg("two", 2, false)), 0))
        m.openInbox(); m.onKey(Key.OK); m.onKey(Key.OK); assertEquals(Screen.THREAD, m.screen)
        m.onKey(Key.SOFT_LEFT); assertEquals(listOf("Reply", "Forward", "Delete"), m.rows)
        m.onKey(Key.DOWN); m.onKey(Key.DOWN); m.onKey(Key.OK)
        assertEquals(Action.Redraw, m.onKey(Key.OK))   // the safe answer is first: nothing is deleted
        m.onKey(Key.OK); m.onKey(Key.DOWN)
        val a = m.onKey(Key.OK) as Action.DeleteMessages
        assertEquals(listOf("two"), a.msgs.map { it.body }); assertFalse(a.all)
        assertEquals(Screen.CHAT, m.screen); assertEquals(listOf("Reply", "< one", "Delete chat"), m.rows)
    }

    @Test fun aWholeChatCanBeDeleted() {
        val m = people(); m.convos = listOf(Convo("0222", "Mum", listOf(Msg("one", 1, false)), 0))
        m.openInbox(); m.onKey(Key.OK); m.onKey(Key.UP); m.onKey(Key.UP)
        assertEquals("Delete chat", m.rows[m.selected])
        m.onKey(Key.OK); m.onKey(Key.DOWN)
        assertTrue((m.onKey(Key.OK) as Action.DeleteMessages).all)
        assertEquals(Screen.INBOX, m.screen); assertTrue(m.convos.isEmpty())
    }

    @Test fun aCallCanBeDeleted() {
        val m = LauncherModel(listOf(MenuItem(CALLLOG_PKG, "Call log")), contactsApp = "p.contacts")
        m.calls = listOf(CallEntry("0222", "Mum", 1, 2), CallEntry("0111", "Dad", 3, 1))
        m.onKey(Key.OK); m.onKey(Key.OK); m.onKey(Key.SOFT_LEFT)
        m.onKey(Key.DIGIT, 2); m.onKey(Key.DOWN)
        assertEquals("0222", (m.onKey(Key.OK) as Action.DeleteCalls).call?.number)
        assertEquals(Screen.CALLLOG, m.screen); assertEquals(1, m.calls.size)
    }
}
