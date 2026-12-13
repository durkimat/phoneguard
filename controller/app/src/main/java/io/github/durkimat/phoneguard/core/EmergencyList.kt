package io.github.durkimat.phoneguard.core

/** What the lock screen's Emergency key offers: the parent's emergency contacts, then the emergency services. Nothing else can be rung from there. */
class EmergencyChoice(val name: String, val number: String)

object EmergencyList {
    const val SERVICES_NUMBER = "112"
    fun choices(contacts: List<ManagedContact>): List<EmergencyChoice> =
        contacts.filter { it.emergency && it.numbers.isNotEmpty() }.map { EmergencyChoice(it.name, it.numbers.first()) } + EmergencyChoice("Emergency services (112)", SERVICES_NUMBER)

    /** The lines of the panel: a heading and up to [show] choices around [pick], the picked one marked. */
    fun lines(list: List<EmergencyChoice>, pick: Int, show: Int = 4): List<String> {
        val from = (pick - show + 1).coerceAtLeast(0)
        return listOf("Emergency calls") + list.indices.drop(from).take(show).map { (if (it == pick) "> " else "  ") + list[it].name }
    }
}
