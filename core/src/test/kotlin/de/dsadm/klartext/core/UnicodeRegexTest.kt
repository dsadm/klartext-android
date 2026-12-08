package de.dsadm.klartext.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class UnicodeRegexTest {
    @Test
    fun `whitespace is unicode-aware on the JVM`() {
        assertEquals(listOf("a", "b"), "a\u00A0b".split(UnicodeRegex("""\s+""")))
    }

    /**
     * Android's ICU regex engine rejects `(?U)` and crashes the keyboard, while the JVM tests pass.
     * So no source outside UnicodeRegex may write it.
     */
    @Test
    fun `no source writes the (?U) flag directly`() {
        val offenders = File("src/main/kotlin").walk()
            .filter { it.isFile && it.extension == "kt" && it.name != "UnicodeRegex.kt" }
            .filter { file -> file.readLines().any { line -> "(?U)" in line && !line.trimStart().startsWith("*") } }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
