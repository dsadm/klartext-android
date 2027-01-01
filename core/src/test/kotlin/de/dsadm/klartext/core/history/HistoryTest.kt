package de.dsadm.klartext.core.history

import de.dsadm.klartext.core.Mode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HistoryTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun entry(id: String, ageDays: Double, text: String = id) =
        HistoryEntry(id = id, text = text, createdAt = now - (ageDays * day).toLong(), source = HistoryEntry.Source.KEYBOARD, modeId = Mode.WOERTLICH.id)

    @Test
    fun `keeps the last seven days, newest first`() {
        val kept = History.kept(listOf(entry("old", 7.5), entry("a", 1.0), entry("b", 0.1), entry("edge", 6.9)), now)
        assertEquals(listOf("b", "a", "edge"), kept.map { it.id })
    }

    @Test
    fun `adding puts the new text on top and drops expired ones`() {
        val added = History.adding(entry("new", 0.0, text = "Hallo Welt."), listOf(entry("a", 2.0), entry("old", 8.0)), now)
        assertEquals(listOf("new", "a"), added.map { it.id })
    }

    @Test
    fun `blank texts are not kept`() {
        val added = History.adding(entry("blank", 0.0, text = "  "), listOf(entry("a", 1.0)), now)
        assertEquals(listOf("a"), added.map { it.id })
    }

    @Test
    fun `never more than the limit`() {
        val many = (1..600).map { entry("e$it", it / 1000.0) }
        val kept = History.kept(many, now)
        assertEquals(History.MAX_ENTRIES, kept.size)
        assertEquals("e1", kept.first().id)
    }
}
