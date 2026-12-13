package io.github.durkimat.phoneguard.launcher

import android.content.Context
import android.net.Uri
import io.github.durkimat.phoneguard.OwnNumber
import io.github.durkimat.phoneguard.core.MmsRules
import java.io.File

/** Reads the picture and group messages the phone's messaging app has stored. Android keeps them apart from ordinary texts. */
object Mms {
    /** One line of a conversation. [sender] is empty for our own. */
    class Item(val people: MmsRules.People, val piece: MmsRules.Piece, val mid: String, val date: Long, val mine: Boolean, val unread: Boolean, val path: String)

    private val URI = Uri.parse("content://mms")
    private const val ROWS = 120
    private const val SENT_REQUEST = 128
    private const val NOT_FETCHED = 130
    private const val RECEIVED = 132

    private class Row(val id: Long, val date: Long, val mine: Boolean, val type: Int, val read: Boolean, val subject: String, val addresses: List<Pair<String, Int>>)

    /** Whether the phone holds an unread one: a cheap question, asked before reading them all. */
    fun anyUnread(c: Context): Boolean = try {
        c.contentResolver.query(URI, arrayOf("_id"), "read=0 AND msg_box=1", null, null)?.use { it.count > 0 } ?: false
    } catch (_: Exception) { false }

    /** The newest messages, or nothing where the phone does not allow reading them. */
    fun items(c: Context): List<Item> = try {
        val rows = rows(c)
        val own = OwnNumber.read(c).ifEmpty { MmsRules.ownFrom(rows.filter { !it.mine }.map { it.addresses }) }
        rows.flatMap { r ->
            val people = MmsRules.people(r.addresses, r.mine, own)
            if (people.others.isEmpty()) return@flatMap emptyList<Item>()
            val pieces = if (r.type == NOT_FETCHED) listOf(MmsRules.Piece("text", 0, "Picture message, not downloaded yet"))
                else MmsRules.pieces(r.subject, parts(c, r.id))
            pieces.mapIndexed { i, p ->
                Item(people, p, "mms${r.id}-$i", r.date, r.mine, !r.mine && !r.read && i == 0, if (p.partId > 0) file(c, p) else "")
            }
        }
    } catch (e: Exception) {
        io.github.durkimat.phoneguard.Log.log(c, "mms: read failed ${e.javaClass.simpleName}")
        emptyList()
    }

    private fun rows(c: Context): List<Row> {
        val out = ArrayList<Row>()
        c.contentResolver.query(URI, arrayOf("_id", "date", "msg_box", "m_type", "read", "sub"), null, null, "date DESC")?.use { cur ->
            while (out.size < ROWS && cur.moveToNext()) {
                val type = cur.getInt(3)
                if (type != SENT_REQUEST && type != NOT_FETCHED && type != RECEIVED) continue   // delivery and read reports
                val box = cur.getInt(2)
                if (box == 3) continue   // a draft
                val id = cur.getLong(0)
                out.add(Row(id, cur.getLong(1) * 1000, box != 1, type, cur.getInt(4) != 0, subject(cur.getString(5)), addresses(c, id)))
            }
        }
        return out
    }

    /** The store keeps a subject's bytes one per character; they are nearly always UTF-8. */
    private fun subject(raw: String?): String = raw?.let { String(it.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) }.orEmpty()

    private fun addresses(c: Context, id: Long): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        c.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)?.use { cur ->
            while (cur.moveToNext()) out.add(cur.getString(0).orEmpty() to cur.getInt(1))
        }
        return out
    }

    private fun parts(c: Context, id: Long): List<MmsRules.Part> {
        val out = ArrayList<MmsRules.Part>()
        c.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text"), "mid=?", arrayOf(id.toString()), "seq")?.use { cur ->
            while (cur.moveToNext()) {
                val part = cur.getLong(0)
                val type = cur.getString(1).orEmpty().lowercase()
                val text = if (type != "text/plain") "" else cur.getString(2)
                    ?: c.contentResolver.openInputStream(Uri.parse("content://mms/part/$part"))?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                out.add(MmsRules.Part(part, type, text))
            }
        }
        return out
    }

    /** A copy of a picture or video the screens can open, made once. Empty when it cannot be read. */
    private fun file(c: Context, p: MmsRules.Piece): String {
        val f = File(File(c.cacheDir, "mms").apply { mkdirs() }, "p${p.partId}." + if (p.kind == "video") "mp4" else if (p.animated) "gif" else "jpg")
        if (f.length() > 0) return f.path
        return try {
            val tmp = File(f.path + ".tmp")
            c.contentResolver.openInputStream(Uri.parse("content://mms/part/${p.partId}"))!!.use { src -> tmp.outputStream().use { src.copyTo(it) } }
            if (tmp.length() > 0 && tmp.renameTo(f)) f.path else ""
        } catch (_: Exception) { "" }
    }
}
