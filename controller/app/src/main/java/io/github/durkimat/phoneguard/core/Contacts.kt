package io.github.durkimat.phoneguard.core

/** A contact the parent keeps from the companion. [fixed]: the child cannot change or delete it. [emergency]: offered on the lock screen. */
data class ManagedContact(val id: String, val name: String, val numbers: List<String>, val fixed: Boolean = true, val emergency: Boolean = false)

object ContactRules {
    /** The digits of a number as typed, keeping a leading +. Empty when there is nothing to ring. */
    fun cleanNumber(s: String): String = (if (s.trim().startsWith("+")) "+" else "") + s.filter { it.isDigit() || it == '*' || it == '#' }

    /** The last nine digits, which are what two writings of one number share (07700 900701 and +447700900701). Short numbers are compared whole. */
    fun key(number: String): String = number.filter { it.isDigit() }.let { if (it.length > 9) it.takeLast(9) else it }

    /**
     * What to do on the phone to bring the parent's contacts in line. [wanted] is the companion's list; [present] maps the id of each parent contact
     * already on the phone to what it says now. [seen] are ids put there before: a contact that is not fixed and was deleted or changed by the child stays
     * as the child left it until the parent edits it (its [stamp] changes); a fixed one is always put back.
     */
    class Plan(val add: List<ManagedContact>, val update: List<ManagedContact>, val remove: List<String>)

    fun stamp(c: ManagedContact): String = c.name + "|" + c.numbers.joinToString(",") + "|" + c.fixed

    fun plan(wanted: List<ManagedContact>, present: Map<String, String>, seen: Map<String, String>): Plan {
        val add = ArrayList<ManagedContact>(); val update = ArrayList<ManagedContact>()
        for (w in wanted) {
            val here = present[w.id]
            val changedByParent = seen[w.id] != stamp(w)
            when {
                here == null -> if (w.fixed || changedByParent) add.add(w)
                changedByParent || (w.fixed && here != w.name + "|" + w.numbers.joinToString(",")) -> update.add(w)
            }
        }
        val ids = wanted.map { it.id }.toSet()
        return Plan(add, update, present.keys.filter { it !in ids })
    }
}
