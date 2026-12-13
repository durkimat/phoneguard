package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small things a phone is expected to do: a text that did not go, forwarding, drafts, speed dial and voicemail. */
class BasicsTest {
    private fun phone() = LauncherModel(listOf(MenuItem("com.android.messaging", "Messages")), contactsApp = "p.contacts", messagesApp = "com.android.messaging")
        .also { it.contacts = listOf(Contact("Dad", listOf("0111")), Contact("Mum", listOf("0222"))) }

    private fun thread(vararg msgs: Msg): LauncherModel {
        val m = phone(); m.convos = listOf(Convo("0222", "Mum", msgs.toList(), 0))
        m.openInbox(); m.onKey(Key.OK); m.onKey(Key.OK); assertEquals(Screen.THREAD, m.screen)
        return m
    }

    @Test fun aTextThatDidNotGoSaysSoAndCanBeSentAgain() {
        val m = phone(); m.convos = listOf(Convo("0222", "Mum", listOf(Msg("late", 1, true, failed = true)), 0))
        m.openInbox(); assertEquals(listOf("! Mum"), m.rows)
        m.onKey(Key.OK); assertTrue(m.rows.contains("! Not sent: late"))
        m.onKey(Key.OK); m.onKey(Key.SOFT_LEFT); assertEquals("Send again", m.rows[0])
        assertEquals("late", (m.onKey(Key.OK) as Action.Resend).msg.body)
        assertEquals(Screen.THREAD, m.screen)
    }

    @Test fun aTextIsForwardedWithItsWords() {
        val m = thread(Msg("tea at six", 1, false))
        m.onKey(Key.SOFT_LEFT); m.onKey(Key.DOWN); m.onKey(Key.OK)
        assertEquals(Screen.WRITE, m.screen); assertEquals("", m.writeTo); assertEquals("tea at six", m.writeText)
    }

    @Test fun aHalfWrittenTextIsStillThereAndGoesWhenRubbedOut() {
        val kept = HashMap<String, String>()
        val m = thread(Msg("hello", 1, false)); m.onDraft = { k, t -> if (t.isEmpty()) kept.remove(k) else kept[k] = t }
        m.onKey(Key.OK); assertEquals(Screen.WRITE, m.screen)
        m.onKey(Key.DIGIT, 4, 0); assertEquals(1, kept.size)
        m.onKey(Key.END); assertEquals(Screen.HOME, m.screen)
        val again = thread(Msg("hello", 1, false)); again.drafts = kept.toMap(); again.onKey(Key.OK)
        assertEquals(kept["0222"], again.writeText)
        again.onDraft = m.onDraft
        again.onKey(Key.SOFT_RIGHT); assertTrue(kept.isEmpty())
    }

    @Test fun aContactGoesOnAKeyAndHoldingItRings() {
        val m = phone(); val set = HashMap<Int, String>(); m.onSpeedDial = { k, n -> set[k] = n }
        m.onKey(Key.SOFT_RIGHT); m.onKey(Key.DOWN); m.onKey(Key.OK); assertEquals(Screen.CONTACT, m.screen)
        assertEquals("Speed dial", m.rows.last())
        m.onKey(Key.UP); m.onKey(Key.OK); assertEquals("Speed dial", m.title); assertEquals("Voicemail", m.rows[0])
        m.onKey(Key.DIGIT, 3); assertEquals("0222", set[3]); assertEquals(Screen.CONTACT, m.screen); assertEquals("Speed dial: key 3", m.rows.last())
        m.goHome(); m.onKey(Key.DIGIT, 3)
        assertEquals(Action.PlaceCall("0222"), m.heldDigit(3))
    }

    @Test fun holdingOneIsVoicemailAndAnEmptyKeySaysSo() {
        val m = phone(); m.onKey(Key.DIGIT, 1); assertEquals(Action.Voicemail, m.heldDigit(1)); assertEquals(Screen.HOME, m.screen)
        m.onKey(Key.DIGIT, 5); assertEquals(Action.Redraw, m.heldDigit(5)); assertEquals("5", m.dialNumber)
    }

    @Test fun aPhotoGoesWithATextAndAGroupReplyGoesToEveryone() {
        val m = thread(Msg("hello", 1, false)); m.photosAllowed = true
        m.onKey(Key.OK); m.onKey(Key.DOWN); assertEquals(WriteButton.PHOTO, m.writeButtons.last())
        while (m.writeButton != WriteButton.PHOTO) m.onKey(Key.RIGHT)
        assertEquals(Action.PickPhoto, m.onKey(Key.OK)); m.photoChosen("content://p/1")
        val a = m.onKey(Key.OK) as Action.SendMms
        assertEquals(listOf("0222") to "content://p/1", a.to to a.photo)

        val g = phone(); g.convos = listOf(Convo("0222", "Dad, Mum", listOf(Msg("tea", 1, false)), 0, "group:0111,0222", members = listOf("0111", "0222")))
        g.openInbox(); g.onKey(Key.OK); assertEquals("Reply to all", g.rows[0])
        g.onKey(Key.UP); g.onKey(Key.OK); assertEquals(Screen.WRITE, g.screen)
        g.onKey(Key.DIGIT, 4, 0)
        val r = g.onKey(Key.OK) as Action.SendMms
        assertEquals(listOf("0111", "0222") to "group:0111,0222", r.to to r.group)
    }
}
