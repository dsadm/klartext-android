package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpeakerLinkerTest {
    private val anna = floatArrayOf(1f, 0f, 0f)
    private val ben = floatArrayOf(0f, 1f, 0f)
    private val cem = floatArrayOf(0f, 0f, 1f)
    private fun near(v: FloatArray) = FloatArray(v.size) { v[it] * 0.9f + 0.05f }

    @Test
    fun `voices of the first block become new speakers`() {
        val linker = SpeakerLinker(threshold = 0.5f)
        assertEquals(mapOf(0 to 0, 1 to 1), linker.link(mapOf(0 to anna, 1 to ben)))
    }

    @Test
    fun `a known voice keeps its speaker in later blocks`() {
        val linker = SpeakerLinker(threshold = 0.5f)
        linker.link(mapOf(0 to anna, 1 to ben))
        assertEquals(mapOf(0 to 1, 1 to 0), linker.link(mapOf(0 to near(ben), 1 to near(anna))))
    }

    @Test
    fun `an unknown voice becomes a new speaker`() {
        val linker = SpeakerLinker(threshold = 0.5f)
        linker.link(mapOf(0 to anna, 1 to ben))
        assertEquals(mapOf(0 to 2, 1 to 0), linker.link(mapOf(0 to cem, 1 to anna)))
    }

    @Test
    fun `two voices of one block never share a speaker while there is room`() {
        val linker = SpeakerLinker(threshold = 0.5f)
        linker.link(mapOf(0 to anna))
        val almostAnna = floatArrayOf(0.8f, 0.6f, 0f)
        assertEquals(mapOf(0 to 1, 1 to 0), linker.link(mapOf(0 to almostAnna, 1 to near(anna))))
    }

    @Test
    fun `with a fixed number of speakers an extra voice goes to the most similar one`() {
        val linker = SpeakerLinker(threshold = 0.5f, maxSpeakers = 2)
        linker.link(mapOf(0 to anna, 1 to ben))
        val mostlyBen = floatArrayOf(0f, 0.4f, 0.3f)
        assertEquals(mapOf(0 to 0, 1 to 1, 2 to 1), linker.link(mapOf(0 to anna, 1 to ben, 2 to mostlyBen)))
    }

    private val unusable = floatArrayOf(0f, 0f, 0f)

    @Test
    fun `an unusable voice gets one stable speaker of its own instead of a new one every block`() {
        val linker = SpeakerLinker(threshold = 0.5f)
        assertEquals(mapOf(0 to 1, 1 to 0), linker.link(mapOf(0 to unusable, 1 to anna)))
        assertEquals(mapOf(0 to 1, 1 to 2), linker.link(mapOf(0 to unusable, 1 to ben)))
        assertEquals(mapOf(0 to 1), linker.link(mapOf(0 to floatArrayOf(Float.NaN, 1f, 0f))))
    }

    @Test
    fun `an unusable voice does not change what known speakers sound like`() {
        val linker = SpeakerLinker(threshold = 0.5f)
        linker.link(mapOf(0 to anna))
        linker.link(mapOf(0 to unusable))
        assertEquals(mapOf(0 to 0), linker.link(mapOf(0 to near(anna))))
    }

    @Test
    fun `with all speakers known an unusable voice joins one not talking in this block`() {
        val linker = SpeakerLinker(threshold = 0.5f, maxSpeakers = 2)
        linker.link(mapOf(0 to anna, 1 to ben))
        assertEquals(mapOf(0 to 1, 1 to 0), linker.link(mapOf(0 to unusable, 1 to anna)))
    }

    @Test
    fun `with a fixed number of speakers a dissimilar voice still joins an existing one`() {
        val linker = SpeakerLinker(threshold = 0.5f, maxSpeakers = 1)
        linker.link(mapOf(0 to ben))
        assertEquals(mapOf(0 to 0), linker.link(mapOf(0 to cem)))
    }
}
