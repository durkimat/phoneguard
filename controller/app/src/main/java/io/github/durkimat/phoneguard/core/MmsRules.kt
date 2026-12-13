package io.github.durkimat.phoneguard.core

/** How a picture or group message is read into what Messages shows. No Android here, so it is tested. */
object MmsRules {
    /** One part of a message: a picture, some words, or anything else it carries. */
    data class Part(val id: Long, val type: String, val text: String = "")

    /** One line of a conversation made from a message: [kind] is "text", "image" or "video"; [partId] is the file it shows. */
    data class Piece(val kind: String, val partId: Long, val body: String, val animated: Boolean = false)

    const val FROM = 137
    const val TO = 151
    const val CC = 130
    private const val SELF = "insert-address-token"

    /** Each picture or video is a line of its own, the words going with the first; anything else it carries is named. */
    fun pieces(subject: String, parts: List<Part>): List<Piece> {
        val words = parts.filter { it.type == "text/plain" }.joinToString("\n") { it.text.trim() }.trim().ifEmpty { subject.trim() }
        val media = parts.filter { it.type.startsWith("image/") || it.type.startsWith("video/") }
        if (media.isNotEmpty()) return media.mapIndexed { i, p ->
            val kind = if (p.type.startsWith("video/")) "video" else "image"
            val marker = if (kind == "video") "[video]" else "[photo]"
            Piece(kind, p.id, if (i == 0 && words.isNotEmpty()) "$marker $words" else marker, animated = p.type == "image/gif")
        }
        val other = parts.filter { it.type != "text/plain" && it.type != "application/smil" }
        val extra = when {
            other.any { it.type.startsWith("audio/") } -> "[sound]"
            other.any { it.type.contains("vcard", ignoreCase = true) } -> "[contact card]"
            other.isNotEmpty() -> "[file]"
            else -> ""
        }
        return listOf(Piece("text", 0, listOf(extra, words).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "(empty message)" }))
    }

    /** Numbers written differently are the same person: the last nine digits. */
    fun key(number: String): String = number.filter { it.isDigit() }.let { if (it.length >= 7) it.takeLast(9) else number.lowercase() }

    /** This phone's own number, when the SIM does not say: who a message to one person only was sent to. */
    fun ownFrom(inbound: List<List<Pair<String, Int>>>): String =
        inbound.mapNotNull { a -> a.filter { it.second == TO || it.second == CC }.map { it.first }.filter { it != SELF }.distinct().singleOrNull() }
            .groupingBy { key(it) }.eachCount().maxByOrNull { it.value }?.key.orEmpty()

    /** [sender] is who sent it (empty when we did); [others] is everyone in the conversation but this phone. */
    data class People(val sender: String, val others: List<String>) { val group get() = others.size > 1 }

    fun people(addresses: List<Pair<String, Int>>, mine: Boolean, own: String): People {
        val real = addresses.filter { it.first.isNotBlank() && it.first != SELF }
        val sender = if (mine) "" else real.firstOrNull { it.second == FROM }?.first.orEmpty()
        val toMe = addresses.filter { it.second == TO || it.second == CC }.map { it.first }.distinct()
        // A message received by one number only is between two people, whatever we know about our own.
        if (!mine && toMe.size <= 1) return People(sender, listOfNotNull(sender.ifEmpty { null }))
        val ownKey = if (own.isEmpty()) "" else key(own)
        val others = real.filter { !(mine && it.second == FROM) && key(it.first) != ownKey }.map { it.first }.distinctBy { key(it) }
        return People(sender, others)
    }

    /** The identity of a group conversation: the same people, whoever wrote. */
    fun groupId(others: List<String>): String = "group:" + others.map { key(it) }.sorted().joinToString(",")
}
