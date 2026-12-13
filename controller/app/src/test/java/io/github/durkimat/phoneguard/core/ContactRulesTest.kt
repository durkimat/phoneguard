package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactRulesTest {
    private fun c(id: String, name: String = "Mum", n: String = "07700900001", fixed: Boolean = true) = ManagedContact(id, name, listOf(n), fixed)
    private fun now(x: ManagedContact) = x.name + "|" + x.numbers.joinToString(",")
    private fun ids(l: List<ManagedContact>) = l.map { it.id }

    @Test fun numbersAreComparedByTheirEnd() {
        assertEquals(ContactRules.key("07700 900701"), ContactRules.key("+447700900701"))
        assertEquals("+447700900701", ContactRules.cleanNumber(" +44 7700-900 701"))
        assertEquals("999", ContactRules.key("999"))
    }

    @Test fun newOnesAreAdded() = assertEquals(listOf("a"), ids(ContactRules.plan(listOf(c("a")), emptyMap(), emptyMap()).add))

    @Test fun aFixedOneComesBackAndIsPutRight() {
        val w = c("a"); val seen = mapOf("a" to ContactRules.stamp(w))
        assertEquals(listOf("a"), ids(ContactRules.plan(listOf(w), emptyMap(), seen).add))
        assertEquals(listOf("a"), ids(ContactRules.plan(listOf(w), mapOf("a" to "Muum|1"), seen).update))
        assertEquals(0, ContactRules.plan(listOf(w), mapOf("a" to now(w)), seen).update.size)
    }

    @Test fun aChildsChangeToOneThatIsNotFixedIsKept() {
        val w = c("a", fixed = false); val seen = mapOf("a" to ContactRules.stamp(w))
        assertEquals(0, ContactRules.plan(listOf(w), emptyMap(), seen).add.size)   // deleted by the child
        assertEquals(0, ContactRules.plan(listOf(w), mapOf("a" to "Nan|2"), seen).update.size)   // changed by the child
        val edited = c("a", "Mummy", fixed = false)   // the parent edits it: it applies again
        assertEquals(listOf("a"), ids(ContactRules.plan(listOf(edited), mapOf("a" to "Nan|2"), seen).update))
        assertEquals(listOf("a"), ids(ContactRules.plan(listOf(edited), emptyMap(), seen).add))
    }

    @Test fun onesTheParentRemovedGo() = assertEquals(listOf("old"), ContactRules.plan(emptyList(), mapOf("old" to "x|1"), emptyMap()).remove)
}
