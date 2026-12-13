package io.github.durkimat.phoneguard.core

import org.junit.Assert.assertEquals
import org.junit.Test

class EmergencyListTest {
    private fun c(name: String, emergency: Boolean) = ManagedContact(name, name, listOf("0770$name"), emergency = emergency)

    @Test fun onlyMarkedContactsAndTheServices() {
        val l = EmergencyList.choices(listOf(c("Mum", true), c("Friend", false), c("Dad", true)))
        assertEquals(listOf("Mum", "Dad", "Emergency services (112)"), l.map { it.name })
        assertEquals("112", l.last().number); assertEquals("0770Mum", l.first().number)
        assertEquals(listOf("Emergency services (112)"), EmergencyList.choices(emptyList()).map { it.name })
    }

    @Test fun theListScrollsWithThePick() {
        val l = EmergencyList.choices((1..6).map { c("P$it", true) })
        assertEquals(listOf("Emergency calls", "> P1", "  P2", "  P3", "  P4"), EmergencyList.lines(l, 0))
        assertEquals(listOf("Emergency calls", "  P3", "  P4", "  P5", "> P6"), EmergencyList.lines(l, 5))
    }
}
