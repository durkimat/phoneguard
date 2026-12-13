package io.github.durkimat.phoneguard

import io.github.durkimat.phoneguard.core.MmsRules
import io.github.durkimat.phoneguard.core.MmsRules.Part
import org.junit.Assert.*
import org.junit.Test

class MmsRulesTest {
    private val me = "07700900000"
    private val mum = "07700900001"
    private val dad = "07700900002"

    @Test fun theWordsGoWithTheFirstPicture() {
        val p = MmsRules.pieces("", listOf(Part(1, "application/smil"), Part(2, "image/jpeg"), Part(3, "image/gif"), Part(4, "text/plain", "look")))
        assertEquals(listOf("[photo] look", "[photo]"), p.map { it.body })
        assertEquals(listOf(2L, 3L), p.map { it.partId })
        assertTrue(p[1].animated)
    }

    @Test fun otherThingsAreNamed() {
        assertEquals("[sound]", MmsRules.pieces("", listOf(Part(1, "audio/amr"))).single().body)
        assertEquals("[contact card] Sam", MmsRules.pieces("", listOf(Part(1, "text/x-vcard"), Part(2, "text/plain", "Sam"))).single().body)
        assertEquals("Party", MmsRules.pieces("Party", emptyList()).single().body)
    }

    @Test fun oneToOneIsNotAGroup() {
        val a = listOf(mum to MmsRules.FROM, me to MmsRules.TO)
        val p = MmsRules.people(a, mine = false, own = "")
        assertEquals(mum, p.sender); assertEquals(listOf(mum), p.others); assertFalse(p.group)
    }

    @Test fun aGroupIsTheSamePeopleWhoeverWrites() {
        val own = MmsRules.ownFrom(listOf(listOf(mum to MmsRules.FROM, me to MmsRules.TO)))
        val fromMum = MmsRules.people(listOf(mum to MmsRules.FROM, me to MmsRules.TO, dad to MmsRules.TO), false, own)
        val fromDad = MmsRules.people(listOf("+447700900002" to MmsRules.FROM, me to MmsRules.TO, mum to MmsRules.TO), false, own)
        val fromMe = MmsRules.people(listOf("insert-address-token" to MmsRules.FROM, mum to MmsRules.TO, dad to MmsRules.TO), true, own)
        assertTrue(fromMum.group)
        assertEquals(MmsRules.groupId(fromMum.others), MmsRules.groupId(fromDad.others))
        assertEquals(MmsRules.groupId(fromMum.others), MmsRules.groupId(fromMe.others))
    }
}
