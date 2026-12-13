package io.github.durkimat.phoneguard.core

import java.io.ByteArrayOutputStream

/**
 * A picture or group message as the network takes it: the OMA "MMS Encapsulation" M-Send.req, which Android sends as given but
 * does not build. Only what we need: a list of numbers, and parts of plain text and JPEG. No Android here, so it is tested.
 */
object MmsPdu {
    /** One part: [type] is "text/plain" or "image/jpeg". */
    class Part(val type: String, val name: String, val data: ByteArray)

    fun sendReq(id: String, to: List<String>, parts: List<Part>): ByteArray {
        val o = ByteArrayOutputStream()
        fun header(field: Int) = o.write(field)
        header(0x8C); o.write(0x80)                       // message type: m-send-req
        header(0x98); text(o, id)                         // transaction id
        header(0x8D); o.write(0x92)                       // MMS version 1.2
        header(0x89); o.write(1); o.write(0x81)           // from: the network fills in our number
        for (n in to) { header(0x97); text(o, n.filter { it.isDigit() || it == '+' } + "/TYPE=PLMN") }
        header(0x84); o.write(0xA3)                       // content type, which must come last: multipart/mixed
        uintvar(o, parts.size)
        for (p in parts) {
            val head = ByteArrayOutputStream()
            when (p.type) {
                "text/plain" -> { head.write(0x03); head.write(0x83); head.write(0x81); head.write(0xEA) }   // text/plain; charset=utf-8
                "image/jpeg" -> head.write(0x9E)
                else -> text(head, p.type)
            }
            head.write(0x8E); text(head, p.name)          // content location: the file's name
            uintvar(o, head.size()); uintvar(o, p.data.size)
            o.write(head.toByteArray()); o.write(p.data)
        }
        return o.toByteArray()
    }

    private fun text(o: ByteArrayOutputStream, s: String) { o.write(s.toByteArray(Charsets.UTF_8)); o.write(0) }

    /** Seven bits a byte, the high bit saying another follows. */
    fun uintvar(o: ByteArrayOutputStream, value: Int) {
        var shift = 28
        while (shift > 0 && value ushr shift == 0) shift -= 7
        while (shift > 0) { o.write(((value ushr shift) and 0x7F) or 0x80); shift -= 7 }
        o.write(value and 0x7F)
    }
}
