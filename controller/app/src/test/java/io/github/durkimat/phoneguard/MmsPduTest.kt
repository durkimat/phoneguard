package io.github.durkimat.phoneguard

import io.github.durkimat.phoneguard.core.MmsPdu
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class MmsPduTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun z(s: String) = s.toByteArray() + 0

    @Test fun numbersOfAnySizeAreWrittenSevenBitsAByte() {
        fun v(n: Int) = ByteArrayOutputStream().also { MmsPdu.uintvar(it, n) }.toByteArray().map { it.toInt() and 0xFF }
        assertEquals(listOf(0), v(0)); assertEquals(listOf(0x7F), v(127)); assertEquals(listOf(0x81, 0x00), v(128)); assertEquals(listOf(0x82, 0xC1, 0x10), v(41104))
    }

    @Test fun aMessageToTwoPeopleWithWords() {
        val pdu = MmsPdu.sendReq("t1", listOf("07700 900001", "+447700900002"), listOf(MmsPdu.Part("text/plain", "a.txt", "hi".toByteArray())))
        val want = bytes(0x8C, 0x80, 0x98) + z("t1") + bytes(0x8D, 0x92, 0x89, 0x01, 0x81, 0x97) + z("07700900001/TYPE=PLMN") + bytes(0x97) + z("+447700900002/TYPE=PLMN") +
            bytes(0x84, 0xA3, 0x01, 11, 2, 0x03, 0x83, 0x81, 0xEA, 0x8E) + z("a.txt") + "hi".toByteArray()
        assertArrayEquals(want, pdu)
    }
}
