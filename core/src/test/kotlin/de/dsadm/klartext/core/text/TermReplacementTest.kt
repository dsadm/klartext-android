package de.dsadm.klartext.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Rules as typed in the Wörterbuch; same behaviour as Blitztext's `TermReplacement.cleaned` and `saving`. */
class TermReplacementTest {
    private val a = TermReplacement("mfg", "Mit freundlichen Grüßen")
    private val b = TermReplacement("lg", "Liebe Grüße")
    private val c = TermReplacement("vg", "Viele Grüße")

    @Test
    fun `the written side keeps its lines, the spoken side becomes one line, edges go`() {
        assertEquals(
            TermReplacement("meine signatur", "Viele Grüße\nAnna\nBlackboat"),
            TermReplacement.cleaned(spoken = " meine\nsignatur ", written = "\nViele Grüße\r\nAnna\rBlackboat \n\n"),
        )
    }

    @Test
    fun `an edited rule keeps its place`() {
        val edited = TermReplacement("lieber gruß", "Liebe Grüße\nAnna")
        assertEquals(listOf(a, edited, c), TermReplacement.saving(edited, replacing = b.id, rules = listOf(a, b, c)))
    }

    @Test
    fun `an edited rule replaces another one with the same spoken text`() {
        val edited = TermReplacement("MFG", "Liebe Grüße")
        assertEquals(listOf(edited, c), TermReplacement.saving(edited, replacing = b.id, rules = listOf(a, b, c)))
        val first = TermReplacement("VG", "x")
        assertEquals(listOf(first, b), TermReplacement.saving(first, replacing = a.id, rules = listOf(a, b, c)))
    }

    @Test
    fun `a new rule goes to the end and replaces an old one with the same spoken text`() {
        val again = TermReplacement("Mfg", "MfG")
        assertEquals(listOf(b, again), TermReplacement.saving(again, rules = listOf(a, b)))
    }

    @Test
    fun `a rule deleted meanwhile is added again when its edit is saved`() {
        assertEquals(listOf(a, b), TermReplacement.saving(b, replacing = "lg", rules = listOf(a)))
    }
}
