package io.github.durkimat.phoneguard.core

import org.json.JSONArray
import org.json.JSONObject

/** What a backup holds and how it goes back: nothing already on the phone is replaced or doubled. */
object BackupData {
    /** Numbers match on their last nine digits (07... and +447... are one person); names of services match as written. */
    fun numberKey(address: String): String {
        val digits = address.filter { it.isDigit() }
        return if (digits.length >= 7 && address.none { it.isLetter() }) digits.takeLast(9) else address.trim().lowercase()
    }

    fun objects(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    private fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }

    fun contact(name: String, numbers: List<String>): JSONObject = JSONObject().put("n", name).put("p", JSONArray(numbers))
    fun numbers(o: JSONObject) = strings(o.optJSONArray("p"))

    /** A contact is already there when one of the same name has one of its numbers (or neither has any). */
    fun newContacts(saved: List<JSONObject>, have: List<Pair<String, List<String>>>): List<JSONObject> {
        val there = have.map { (n, p) -> n.trim().lowercase() to p.map(::numberKey).toSet() }
        return saved.filter { s ->
            val name = s.optString("n").trim().lowercase(); val keys = numbers(s).map(::numberKey).toSet()
            name.isNotEmpty() && there.none { (n, p) -> n == name && (p.any { it in keys } || (keys.isEmpty())) }
        }
    }

    /** A text: a = number, b = words, d = when, m = sent by this phone, f = did not go; g/who = group. */
    fun text(address: String, body: String, at: Long, mine: Boolean, failed: Boolean = false, group: String = "", members: List<String> = emptyList()): JSONObject =
        JSONObject().put("a", address).put("b", body).put("d", at).put("m", mine).also {
            if (failed) it.put("f", true)
            if (group.isNotEmpty()) it.put("g", group).put("who", JSONArray(members))
        }

    /** The texts in [more] that are not already in [have]: same person, words and direction within two minutes is one text. */
    fun newTexts(more: List<JSONObject>, have: List<JSONObject>): List<JSONObject> {
        fun id(t: JSONObject) = listOf(t.optString("g").ifEmpty { numberKey(t.optString("a")) }, t.optString("b"), t.optBoolean("m").toString()).joinToString("\u0001")
        val seen = HashMap<String, MutableList<Long>>()
        for (t in have) seen.getOrPut(id(t)) { mutableListOf() }.add(t.optLong("d"))
        return more.filter { t ->
            val times = seen.getOrPut(id(t)) { mutableListOf() }
            val fresh = times.none { Math.abs(it - t.optLong("d")) < 120_000 }
            if (fresh) times.add(t.optLong("d"))
            fresh
        }
    }

    fun newCalls(saved: List<JSONObject>, have: List<Pair<String, Long>>): List<JSONObject> {
        val there = have.map { numberKey(it.first) to it.second / 1000 }.toSet()
        return saved.filter { numberKey(it.optString("n")) to it.optLong("t") / 1000 !in there }
    }

    /** The launcher's saved choices that belong to the child, not to this one handset (drafts, seen marks and timers do not). */
    fun isChoice(key: String) = key.startsWith("opt_") || key in setOf("theme", "font", "menu_style", "predictive", "speaker", "spectrum", "pairs_best", "shooter_best", "snake_best")

    /** Saved settings with their types, so they go back as they were. */
    fun prefs(all: Map<String, Any?>, keep: (String) -> Boolean): JSONObject = JSONObject().also { out ->
        for ((k, v) in all.toSortedMap()) if (keep(k)) when (v) {
            is String -> out.put(k, JSONArray().put("s").put(v))
            is Boolean -> out.put(k, JSONArray().put("b").put(v))
            is Int -> out.put(k, JSONArray().put("i").put(v))
            is Long -> out.put(k, JSONArray().put("l").put(v))
        }
    }
    fun value(o: JSONArray): Any? = when (o.optString(0)) { "s" -> o.getString(1); "b" -> o.getBoolean(1); "i" -> o.getInt(1); "l" -> o.getLong(1); else -> null }

    /** A backup is due once a day on an unmetered network; a parent's "Back up now" ([asked] newer than [done]) goes at once. */
    fun due(now: Long, last: Long, lastTry: Long, asked: Long, done: Long, unmetered: Boolean): Boolean =
        asked > done && now - lastTry >= 60_000 || unmetered && now - last >= 22 * 3_600_000L && now - lastTry >= 3_600_000L
}
