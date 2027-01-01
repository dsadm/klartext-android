package de.dsadm.klartext.core.support

import de.dsadm.klartext.core.text.TermReplacement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Ported from Blitztext's `DictionaryTransferTests.swift`. */
class DictionaryTransferTest {
    private fun rule(spoken: String, written: String) = TermReplacement(spoken = spoken, written = written)

    // Format

    @Test
    fun `format writes terms first then replacements`() {
        val text = DictionaryTransfer.format(
            terms = listOf("Blackboat", "Parakeet"),
            replacements = listOf(rule("n acht n", "n8n"), rule("Bie Os", "bOS")),
        )
        assertEquals("Blackboat\nParakeet\nn acht n -> n8n\nBie Os -> bOS", text)
    }

    @Test
    fun `format of empty dictionary is empty`() {
        assertEquals("", DictionaryTransfer.format(terms = emptyList(), replacements = emptyList()))
    }

    @Test
    fun `format skips empty entries`() {
        val text = DictionaryTransfer.format(
            terms = listOf("  ", "Claude"),
            replacements = listOf(rule("", "x"), rule("y", " "), rule("n acht n", "n8n")),
        )
        assertEquals("Claude\nn acht n -> n8n", text)
    }

    @Test
    fun `round trip keeps everything`() {
        val terms = listOf("Blackboat", "Köln", "OpenAI")
        val rules = listOf(rule("n acht n", "n8n"), rule("zoom call", "Zoom-Call"))
        val parsed = DictionaryTransfer.parse(DictionaryTransfer.format(terms = terms, replacements = rules))
        assertEquals(terms, parsed.terms)
        assertEquals(rules, parsed.replacements)
    }

    // Parse

    @Test
    fun `parse accepts all separators`() {
        val parsed = DictionaryTransfer.parse("a -> b\nc → d\ne => f\ng\th\ni->j\nk→l")
        assertEquals(emptyList<String>(), parsed.terms)
        assertEquals(
            listOf(rule("a", "b"), rule("c", "d"), rule("e", "f"), rule("g", "h"), rule("i", "j"), rule("k", "l")),
            parsed.replacements,
        )
    }

    @Test
    fun `parse trims and skips empty lines`() {
        val parsed = DictionaryTransfer.parse("\n  Claude  \n\n \t \n   n acht n   ->   n8n  \n")
        assertEquals(listOf("Claude"), parsed.terms)
        assertEquals(listOf(rule("n acht n", "n8n")), parsed.replacements)
    }

    @Test
    fun `parse handles windows and old mac line endings`() {
        val parsed = DictionaryTransfer.parse("A\r\nB\rC -> D")
        assertEquals(listOf("A", "B"), parsed.terms)
        assertEquals(listOf(rule("C", "D")), parsed.replacements)
    }

    @Test
    fun `parse splits at the first separator only`() {
        val parsed = DictionaryTransfer.parse("pfeil -> a -> b\nx => y → z")
        assertEquals(listOf(rule("pfeil", "a -> b"), rule("x", "y → z")), parsed.replacements)
    }

    @Test
    fun `parse skips half typed rules`() {
        val parsed = DictionaryTransfer.parse("-> n8n\nn acht n ->\n->\nBlackboat")
        assertEquals(listOf("Blackboat"), parsed.terms)
        assertEquals(emptyList<TermReplacement>(), parsed.replacements)
    }

    @Test
    fun `parse keeps inner spaces and single hyphens`() {
        val parsed = DictionaryTransfer.parse("E-Mail Marketing\nSpace-Bar -> Leertaste")
        assertEquals(listOf("E-Mail Marketing"), parsed.terms)
        assertEquals(listOf(rule("Space-Bar", "Leertaste")), parsed.replacements)
    }

    @Test
    fun `parse of empty text is empty`() {
        assertTrue(DictionaryTransfer.parse("").isEmpty)
        assertTrue(DictionaryTransfer.parse(" \n\t\n ").isEmpty)
    }

    @Test
    fun `parse rejects prose as a whole`() {
        val sentence = DictionaryTransfer.parse("Blackboat\nHallo Paul, kannst du mir das bitte schicken?")
        assertTrue(sentence.rejectedAsProse)
        assertTrue(sentence.isEmpty)
        assertTrue(DictionaryTransfer.parse("Das war ein guter Tag.").rejectedAsProse)
        assertTrue(DictionaryTransfer.parse("eins zwei drei vier fünf sechs").rejectedAsProse)
        assertTrue(DictionaryTransfer.parse("a".repeat(61)).rejectedAsProse)
    }

    @Test
    fun `parse accepts short terms with punctuation`() {
        val parsed = DictionaryTransfer.parse("Dr.\nAmazon Web Services Europe GmbH\nWas ist los -> Hallo, wie geht es dir heute Abend?")
        assertFalse(parsed.rejectedAsProse)
        assertEquals(listOf("Dr.", "Amazon Web Services Europe GmbH"), parsed.terms)
        assertEquals(1, parsed.replacements.size)
    }

    @Test
    fun `merge of prose adds nothing and says so`() {
        val terms = mutableListOf("Alt")
        val rules = mutableListOf<TermReplacement>()
        val result = DictionaryTransfer.merge(
            DictionaryTransfer.parse("Das ist ein ganzer Satz, der nicht ins Wörterbuch gehört."),
            terms = terms,
            replacements = rules,
        )
        assertEquals(listOf("Alt"), terms)
        assertTrue(result.rejectedAsProse)
        assertEquals("Das sieht nach normalem Text aus, nicht nach einem Wörterbuch. Es wurde nichts hinzugefügt.", result.message)
    }

    @Test
    fun `format leaves out entries that would come back as a different rule`() {
        val terms = listOf("A->B", "Claude")
        val rules = listOf(rule("x → y", "z"), rule("n acht n", "n8n"), rule("pfeil", "a -> b"))
        val text = DictionaryTransfer.format(terms = terms, replacements = rules)
        assertEquals("Claude\nn acht n -> n8n\npfeil -> a -> b", text)
        val parsed = DictionaryTransfer.parse(text)
        assertEquals(listOf("Claude"), parsed.terms)
        assertEquals(listOf(rule("n acht n", "n8n"), rule("pfeil", "a -> b")), parsed.replacements)
        assertEquals(2, DictionaryTransfer.unexportableCount(terms = terms, replacements = rules))
        assertEquals(
            "1 Begriff und 2 Ersetzungen kopiert. 2 Einträge enthalten einen Pfeil oder Tab und wurden nicht kopiert.",
            DictionaryTransfer.copyMessage(terms = terms, replacements = rules),
        )
    }

    @Test
    fun `copy message without skipped entries`() {
        assertEquals(
            "2 Begriffe und 1 Ersetzung kopiert.",
            DictionaryTransfer.copyMessage(terms = listOf("A", "B"), replacements = listOf(rule("x", "y"))),
        )
    }

    @Test
    fun `merge reports rules kept because they differ`() {
        val terms = mutableListOf<String>()
        val rules = mutableListOf(rule("kai", "Kai"))
        val result = DictionaryTransfer.merge(
            DictionaryTransfer.parse("kai -> KI\nKAI -> Kai\nzoom call -> Zoom-Call"),
            terms = terms,
            replacements = rules,
        )
        assertEquals(listOf(rule("kai", "Kai"), rule("zoom call", "Zoom-Call")), rules)
        assertEquals(1, result.addedReplacements)
        assertEquals(1, result.keptDifferentReplacements)
        assertEquals("1 Ersetzung hinzugefügt. 1 Ersetzung nicht übernommen, weil sie hier anders geschrieben wird.", result.message)
        val same = mutableListOf(rule("kai", "Kai"))
        val onlyConflict = DictionaryTransfer.merge(DictionaryTransfer.parse("kai -> KI"), terms = terms, replacements = same)
        assertEquals(
            "Alles davon steht schon im Wörterbuch. 1 Ersetzung nicht übernommen, weil sie hier anders geschrieben wird.",
            onlyConflict.message,
        )
    }

    // Merge

    @Test
    fun `merge adds new entries and keeps existing ones`() {
        val terms = mutableListOf("Blackboat")
        val rules = mutableListOf(rule("n acht n", "n8n"))
        val entries = DictionaryTransfer.parse("Blackboat\nParakeet\nzoom call -> Zoom-Call\nn acht n -> N8N")
        val result = DictionaryTransfer.merge(entries, terms = terms, replacements = rules)
        assertEquals(
            DictionaryTransfer.MergeResult(addedTerms = 1, addedReplacements = 1, found = 4, keptDifferentReplacements = 1),
            result,
        )
        assertEquals(listOf("Blackboat", "Parakeet"), terms)
        // The existing rule keeps its written side, nothing is replaced.
        assertEquals(listOf(rule("n acht n", "n8n"), rule("zoom call", "Zoom-Call")), rules)
    }

    @Test
    fun `merge compares spoken text ignoring case and terms exactly`() {
        val terms = mutableListOf("Claude")
        val rules = mutableListOf(rule("Bie Os", "bOS"))
        val entries = DictionaryTransfer.parse("claude\nClaude\nbie os -> BOS")
        val result = DictionaryTransfer.merge(entries, terms = terms, replacements = rules)
        assertEquals(listOf("Claude", "claude"), terms)
        assertEquals(listOf(rule("Bie Os", "bOS")), rules)
        assertEquals(1, result.addedTerms)
        assertEquals(0, result.addedReplacements)
    }

    @Test
    fun `merge first entry in text wins`() {
        val terms = mutableListOf<String>()
        val rules = mutableListOf<TermReplacement>()
        val entries = DictionaryTransfer.parse("A\nA\nx -> 1\nX -> 2")
        val result = DictionaryTransfer.merge(entries, terms = terms, replacements = rules)
        assertEquals(listOf("A"), terms)
        assertEquals(listOf(rule("x", "1")), rules)
        assertEquals(1, result.addedTerms)
        assertEquals(1, result.addedReplacements)
    }

    @Test
    fun `merge twice adds nothing the second time`() {
        val terms = mutableListOf<String>()
        val rules = mutableListOf<TermReplacement>()
        val entries = DictionaryTransfer.parse("A\nb -> c")
        DictionaryTransfer.merge(entries, terms = terms, replacements = rules)
        val second = DictionaryTransfer.merge(entries, terms = terms, replacements = rules)
        assertEquals(0, second.addedTerms + second.addedReplacements)
        assertEquals(listOf("A"), terms)
        assertEquals(listOf(rule("b", "c")), rules)
    }

    @Test
    fun `merge never removes anything`() {
        val terms = mutableListOf("Alt", "Älter")
        val rules = mutableListOf(rule("a", "b"))
        DictionaryTransfer.merge(DictionaryTransfer.parse("Neu"), terms = terms, replacements = rules)
        assertEquals(listOf("Alt", "Älter", "Neu"), terms)
        assertEquals(listOf(rule("a", "b")), rules)
    }

    // Message

    @Test
    fun messages() {
        fun r(addedTerms: Int = 0, addedReplacements: Int = 0, found: Int = 0) =
            DictionaryTransfer.MergeResult(addedTerms = addedTerms, addedReplacements = addedReplacements, found = found)
        assertEquals("3 Begriffe und 2 Ersetzungen hinzugefügt.", r(3, 2, 5).message)
        assertEquals("1 Begriff und 1 Ersetzung hinzugefügt.", r(1, 1, 2).message)
        assertEquals("4 Begriffe hinzugefügt.", r(4, 0, 9).message)
        assertEquals("1 Ersetzung hinzugefügt.", r(0, 1, 1).message)
        assertEquals("Alles davon steht schon im Wörterbuch.", r(0, 0, 7).message)
        assertTrue(DictionaryTransfer.MergeResult().message.startsWith("Im Text steht kein Wörterbuch."))
    }

    // Several lines

    @Test
    fun `format writes line breaks as escapes`() {
        assertEquals(
            "Grußformel -> Gute Grüße\\nAnna",
            DictionaryTransfer.format(terms = emptyList(), replacements = listOf(rule("Grußformel", "Gute Grüße\nAnna"))),
        )
    }

    @Test
    fun `round trip keeps line breaks and backslashes`() {
        val rules = listOf(
            rule("Grußformel", "Gute Grüße\nAnna\nBlackboat"),
            rule("Windows", "Gute Grüße\r\nAnna"),
            rule("Pfad", "C:\\new\\Ordner"),
            rule("Escape", "ein \\n bleibt Text"),
        )
        val parsed = DictionaryTransfer.parse(DictionaryTransfer.format(terms = listOf("Blackboat"), replacements = rules))
        assertEquals(listOf("Blackboat"), parsed.terms)
        assertEquals(rules.map { it.copy(written = it.written.replace("\r\n", "\n")) }, parsed.replacements)
    }

    @Test
    fun `parse reads a typed line break escape and keeps other backslashes`() {
        assertEquals(listOf(rule("gs", "Gute Grüße\nAnna")), DictionaryTransfer.parse("gs -> Gute Grüße\\nAnna").replacements)
        assertEquals(
            listOf(rule("smiley", "¯\\_(ツ)_/¯"), rule("ende", "Schluss\\")),
            DictionaryTransfer.parse("smiley -> ¯\\_(ツ)_/¯\nende -> Schluss\\").replacements,
        )
    }

    // Kotlin-side: Swift counts Characters (grapheme clusters), so emoji and decomposed umlauts
    // must not push a term over the 60-character limit earlier than in Blitztext.
    @Test
    fun `term length counts characters, not UTF-16 units`() {
        assertFalse(DictionaryTransfer.parse("👍".repeat(60)).rejectedAsProse)
        assertTrue(DictionaryTransfer.parse("👍".repeat(61)).rejectedAsProse)
        assertFalse(DictionaryTransfer.parse("ü".repeat(60)).rejectedAsProse)
    }
}
