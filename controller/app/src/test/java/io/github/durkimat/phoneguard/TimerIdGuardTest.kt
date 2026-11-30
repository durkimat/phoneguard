package io.github.durkimat.phoneguard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android tells two broadcast timers apart by their number and receiver only: the extras do not count. The position reports and the companion check-in
 * both used number 3 on AlarmReceiver, so each replaced the other and reports stopped (found 2026-11-30). No two places may share a number on a receiver.
 */
class TimerIdGuardTest {
    private val call = Regex("""getBroadcast\(\s*[\w.]+\s*,\s*([\w ]+?)\s*,\s*(?:android\.content\.)?Intent\(\s*[\w.]+\s*,\s*(?:[\w.]+\.)?(\w+)::class\.java""")

    private fun uses(): Map<Pair<String, String>, List<String>> {
        val root = File(System.getProperty("user.dir"), "src/main/java")
        return root.walk().filter { it.extension == "kt" }.flatMap { f -> call.findAll(f.readText()).map { (it.groupValues[2] to it.groupValues[1]) to f.name } }
            .groupBy({ it.first }, { it.second })
    }

    @Test fun noTwoTimersShareANumberOnOneReceiver() {
        val found = uses()
        assertEquals(emptyMap<Pair<String, String>, List<String>>(), found.filterValues { it.size > 1 })
        assertTrue("the search must still find the timers", found.keys.count { it.first == "AlarmReceiver" } >= 6)
    }
}
