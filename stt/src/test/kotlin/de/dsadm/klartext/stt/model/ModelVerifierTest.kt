package de.dsadm.klartext.stt.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ModelVerifierTest {
    @TempDir
    lateinit var dir: File

    // Known-good digests, computed independently with `sha256sum`.
    private val hello = ModelFile("a.onnx", "https://example.org/a", sizeBytes = 5,
        sha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824") // "hello"
    private val world = ModelFile("tokens.txt", "https://example.org/t", sizeBytes = 5,
        sha256 = "486ea46224d1bb4fb680f34f7c9ad96a8f24ec88be73ea8e5a6c65260e9cb8a7") // "world"
    private val spec = ModelSpec(id = "test", files = listOf(hello, world))

    @Test
    fun `complete files with matching checksums are ready`() {
        File(dir, "a.onnx").writeText("hello")
        File(dir, "tokens.txt").writeText("world")
        assertEquals(ModelCheck.Ready, ModelVerifier.check(dir, spec))
    }

    @Test
    fun `absent files are reported as missing`() {
        File(dir, "a.onnx").writeText("hello")
        assertEquals(ModelCheck.Missing(listOf("tokens.txt")), ModelVerifier.check(dir, spec))
    }

    @Test
    fun `a file with the right size but different content is corrupt`() {
        File(dir, "a.onnx").writeText("hellO")
        File(dir, "tokens.txt").writeText("world")
        assertEquals(ModelCheck.Corrupt(listOf("a.onnx")), ModelVerifier.check(dir, spec))
    }

    @Test
    fun `a truncated file is corrupt`() {
        File(dir, "a.onnx").writeText("hel")
        File(dir, "tokens.txt").writeText("world")
        assertEquals(ModelCheck.Corrupt(listOf("a.onnx")), ModelVerifier.check(dir, spec))
    }
}
