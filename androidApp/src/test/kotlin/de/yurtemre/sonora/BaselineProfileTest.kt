package de.yurtemre.sonora

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The build ignores a baseline profile rule that matches nothing, so a moved package would silently lose its rules. */
class BaselineProfileTest {
    @Test fun everyAppRuleNamesAPackageThatExists() {
        val roots = listOf("src/main/kotlin", "../shared/src/commonMain/kotlin", "../shared/src/androidMain/kotlin").map(::File)
        val packages = File("src/main/baseline-prof.txt").readLines()
            .mapNotNull { Regex("""^[HSP]*L(de/yurtemre/sonora(?:/\w+)*)/\*""").find(it)?.groupValues?.get(1) }.distinct()
        assertTrue(packages.size > 10)
        assertEquals(emptyList<String>(), packages.filter { p -> roots.none { File(it, p).isDirectory } })
    }
}
