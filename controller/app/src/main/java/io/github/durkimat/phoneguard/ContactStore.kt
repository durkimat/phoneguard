package io.github.durkimat.phoneguard

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.RawContacts
import io.github.durkimat.phoneguard.core.ContactRules
import io.github.durkimat.phoneguard.core.ManagedContact
import org.json.JSONObject

/**
 * Contacts in the phone's own store, so calls and texts show names. The child adds, changes and deletes them on Phone Guard's Contacts screen;
 * the parent's (from the companion, [sync]) carry their id in SOURCE_ID ("pg:<id>") and SYNC1 says whether they are fixed or for emergencies.
 */
object ContactStore {
    const val PREFIX = "pg:"
    private const val FIXED = "f"; private const val EMERGENCY = "e"

    private fun ops(c: Context, list: ArrayList<ContentProviderOperation>): Boolean = try {
        if (list.isNotEmpty()) c.contentResolver.applyBatch(ContactsContract.AUTHORITY, list); true
    } catch (e: Exception) { Log.log(c, "contacts: ${e.javaClass.simpleName} ${e.message?.take(60)}"); false }

    private fun insert(list: ArrayList<ContentProviderOperation>, name: String, numbers: List<String>, sourceId: String?, flags: String?) {
        val at = list.size
        list += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_TYPE, null).withValue(RawContacts.ACCOUNT_NAME, null)
            .withValue(RawContacts.SOURCE_ID, sourceId).withValue(RawContacts.SYNC1, flags).build()
        data(list, name, numbers) { it.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, at) }
    }

    private fun data(list: ArrayList<ContentProviderOperation>, name: String, numbers: List<String>, owner: (ContentProviderOperation.Builder) -> ContentProviderOperation.Builder) {
        list += owner(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)).withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, name).build()
        for (n in numbers) list += owner(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)).withValue(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, n).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build()
    }

    /** Raw contacts of an aggregated contact. */
    private fun rawIds(c: Context, contactId: Long): List<Long> = c.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), RawContacts.CONTACT_ID + "=? AND " + RawContacts.DELETED + "=0", arrayOf(contactId.toString()), null)
        ?.use { cur -> buildList { while (cur.moveToNext()) add(cur.getLong(0)) } }.orEmpty()

    /** Replaces the name and numbers of a raw contact, leaving anything else it holds (a photo, an address). */
    private fun rewrite(list: ArrayList<ContentProviderOperation>, raw: Long, name: String, numbers: List<String>) {
        list += ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI).withSelection(ContactsContract.Data.RAW_CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + " IN (?,?)",
            arrayOf(raw.toString(), StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE)).build()
        data(list, name, numbers) { it.withValue(ContactsContract.Data.RAW_CONTACT_ID, raw) }
    }

    fun add(c: Context, name: String, numbers: List<String>): Boolean = ArrayList<ContentProviderOperation>().let { insert(it, name, numbers, null, null); ops(c, it) }

    fun update(c: Context, contactId: Long, name: String, numbers: List<String>): Boolean {
        val raws = rawIds(c, contactId); if (raws.isEmpty()) return false
        val l = ArrayList<ContentProviderOperation>()
        rewrite(l, raws.first(), name, numbers)
        for (r in raws.drop(1)) rewrite(l, r, name, emptyList())   // the other copies lose their numbers, so none lingers
        return ops(c, l)
    }

    fun delete(c: Context, contactId: Long): Boolean = try {
        c.contentResolver.delete(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId), null, null) > 0
    } catch (e: Exception) { Log.log(c, "contacts delete: ${e.javaClass.simpleName}"); false }

    /** Contact ids that came from the parent. */
    fun parentIds(c: Context): Set<Long> = try {
        c.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID), RawContacts.SOURCE_ID + " LIKE ? AND " + RawContacts.DELETED + "=0", arrayOf("$PREFIX%"), null)
            ?.use { cur -> buildSet { while (cur.moveToNext()) add(cur.getLong(0)) } }.orEmpty()
    } catch (_: Exception) { emptySet() }

    /** Contact ids that the parent marked fixed, and those marked for emergencies. */
    fun marks(c: Context): Pair<Set<Long>, Set<Long>> {
        val fixed = HashSet<Long>(); val sos = HashSet<Long>()
        try {
            c.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID, RawContacts.SYNC1), RawContacts.SOURCE_ID + " LIKE ? AND " + RawContacts.DELETED + "=0", arrayOf("$PREFIX%"), null)?.use { cur ->
                while (cur.moveToNext()) { val f = cur.getString(1).orEmpty(); if (FIXED in f) fixed.add(cur.getLong(0)); if (EMERGENCY in f) sos.add(cur.getLong(0)) }
            }
        } catch (_: Exception) { }
        return fixed to sos
    }

    private fun prefs(c: Context) = c.getSharedPreferences("contacts", Context.MODE_PRIVATE)

    /** What the phone holds for each parent contact now: id to "name|numbers". */
    private fun present(c: Context): Map<String, Pair<Long, String>> {
        val out = HashMap<String, Pair<Long, String>>()
        c.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.SOURCE_ID), RawContacts.SOURCE_ID + " LIKE ? AND " + RawContacts.DELETED + "=0", arrayOf("$PREFIX%"), null)?.use { cur ->
            while (cur.moveToNext()) {
                val raw = cur.getLong(0); var name = ""; val nums = ArrayList<String>()
                c.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1), ContactsContract.Data.RAW_CONTACT_ID + "=?", arrayOf(raw.toString()), ContactsContract.Data._ID)?.use { d ->
                    while (d.moveToNext()) when (d.getString(0)) { StructuredName.CONTENT_ITEM_TYPE -> name = d.getString(1).orEmpty(); Phone.CONTENT_ITEM_TYPE -> nums.add(d.getString(1).orEmpty()) }
                }
                out[cur.getString(1).removePrefix(PREFIX)] = raw to (name + "|" + nums.joinToString(","))
            }
        }
        return out
    }

    /** Brings the parent's contacts on the phone in line with the companion's list (see [ContactRules.plan]). */
    fun sync(c: Context, wanted: List<ManagedContact>) {
        if (c.checkSelfPermission(android.Manifest.permission.WRITE_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        try {
            val seen = JSONObject(prefs(c).getString("seen", "{}") ?: "{}")
            val here = present(c)
            val plan = ContactRules.plan(wanted, here.mapValues { it.value.second }, seen.keys().asSequence().associateWith { seen.getString(it) })
            val l = ArrayList<ContentProviderOperation>()
            fun flags(w: ManagedContact) = (if (w.fixed) FIXED else "") + (if (w.emergency) EMERGENCY else "")
            for (w in plan.add) insert(l, w.name, w.numbers, PREFIX + w.id, flags(w))
            for (w in plan.update) here[w.id]?.let { rewrite(l, it.first, w.name, w.numbers) }
            for (id in plan.remove) here[id]?.let { l += ContentProviderOperation.newDelete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, it.first)).build() }
            // the flags of every parent contact still on the phone follow the companion, whatever the child did to the name
            for (w in wanted) here[w.id]?.let { l += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(RawContacts.CONTENT_URI, it.first)).withValue(RawContacts.SYNC1, flags(w)).build() }
            if (ops(c, l)) prefs(c).edit().putString("seen", JSONObject().also { j -> for (w in wanted) j.put(w.id, ContactRules.stamp(w)) }.toString()).apply()
        } catch (e: Exception) { Log.log(c, "contacts sync: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
    }
}
