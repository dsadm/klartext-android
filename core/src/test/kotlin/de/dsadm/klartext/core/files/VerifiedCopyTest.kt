package de.dsadm.klartext.core.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class VerifiedCopyTest {
    @TempDir
    lateinit var from: File

    @TempDir
    lateinit var to: File

    // sha256("hello"), computed independently with `sha256sum`.
    private val helloSha = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"

    private fun source(text: String) = File(from, "model.bin").apply { writeText(text) }

    @Test
    fun `matching bytes land at the target and the source stays`() {
        val src = source("hello")
        val target = File(to, "model.bin")

        assertTrue(VerifiedCopy.copy(src, target, sizeBytes = 5, sha256 = helloSha))

        assertEquals("hello", target.readText())
        assertTrue(src.isFile)
        assertEquals(listOf("model.bin"), to.list()!!.toList())
    }

    @Test
    fun `the checksum is compared without regard to case`() {
        assertTrue(VerifiedCopy.copy(source("hello"), File(to, "m"), 5, helloSha.uppercase()))
    }

    @Test
    fun `different content of the same size leaves nothing behind`() {
        val target = File(to, "model.bin")

        assertFalse(VerifiedCopy.copy(source("hellO"), target, sizeBytes = 5, sha256 = helloSha))

        assertFalse(target.exists())
        assertEquals(emptyList<String>(), to.list()!!.toList())
    }

    @Test
    fun `a file of the wrong size is rejected`() {
        assertFalse(VerifiedCopy.copy(source("hell"), File(to, "m"), sizeBytes = 5, sha256 = helloSha))
        assertEquals(emptyList<String>(), to.list()!!.toList())
    }

    @Test
    fun `a rejected copy keeps an older target untouched`() {
        val target = File(to, "model.bin").apply { writeText("older") }

        assertFalse(VerifiedCopy.copy(source("hellO"), target, 5, helloSha))

        assertEquals("older", target.readText())
    }

    @Test
    fun `a good copy replaces an older target`() {
        val target = File(to, "model.bin").apply { writeText("older") }

        assertTrue(VerifiedCopy.copy(source("hello"), target, 5, helloSha))

        assertEquals("hello", target.readText())
    }

    @Test
    fun `missing parent directories are created`() {
        val target = File(to, "a/b/model.bin")
        assertTrue(VerifiedCopy.copy(source("hello"), target, 5, helloSha))
        assertEquals("hello", target.readText())
    }

    @Test
    fun `a read error fails loudly and leaves no partial file`() {
        assertThrows<IOException> { VerifiedCopy.copy(File(from, "absent"), File(to, "m"), 5, helloSha) }
        assertEquals(emptyList<String>(), to.list()!!.toList())
    }
}
