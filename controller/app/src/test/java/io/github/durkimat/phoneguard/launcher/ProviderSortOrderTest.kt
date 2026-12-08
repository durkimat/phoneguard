package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Android's text and call stores refuse "LIMIT" in a sort order (checked strictly since a 2026 security fix): the query fails and nothing shows. */
class ProviderSortOrderTest {
    @Test fun noLimitIsSmuggledIntoASortOrder() {
        val bad = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().filter { Regex("\"[^\"]*\\b(DESC|ASC) LIMIT\\b").containsMatchIn(it) && !it.contains("SELECT") }.map { "${f.name}: ${it.trim()}" }
        }.toList()
        assertEquals(emptyList<String>(), bad)
    }
}
