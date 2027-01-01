package de.dsadm.klartext.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModeTest {
    private val email = Mode.Custom("custom-1", "Als E-Mail", "Schreib eine E-Mail.")

    @Test
    fun `only Woertlich works without a provider`() {
        assertEquals(listOf(Mode.WOERTLICH), Mode.builtIn.filterNot { it.needsProvider })
        assertTrue(email.needsProvider)
    }

    @Test
    fun `the built-in ids are the names stored since version 0_1`() {
        assertEquals(listOf("WOERTLICH", "SAUBER", "GELASSEN", "LOCKER"), Mode.builtIn.map { it.id })
    }

    @Test
    fun `an id finds its built-in or own mode, an unknown one nothing`() {
        assertEquals(Mode.LOCKER, Mode.find("LOCKER", listOf(email)))
        assertEquals(email, Mode.find("custom-1", listOf(email)))
        assertNull(Mode.find("custom-2", listOf(email)))
        assertNull(Mode.find(null, listOf(email)))
    }

    @Test
    fun `new own modes get ids of their own and no blank edges`() {
        val a = Mode.Custom.new(" Als E-Mail ", "\nSchreib eine E-Mail. ")
        assertEquals("Als E-Mail" to "Schreib eine E-Mail.", a.name to a.instruction)
        assertEquals(2, setOf(a.id, Mode.Custom.new("Als E-Mail", "x").id).size)
    }
}
