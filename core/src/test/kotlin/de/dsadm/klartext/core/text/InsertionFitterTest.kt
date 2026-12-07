package de.dsadm.klartext.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class InsertionFitterTest {
    private fun fit(text: String, before: String, after: String) = InsertionFitter.fit(text, before = before, after = after)

    /** Ported 1:1 from `InsertionFitterTests` in DictationEdgeTests.swift. */
    @Nested
    inner class Ported {
        @Test
        fun `adds space between words`() {
            assertEquals(" und dann los.", fit("Und dann los.", before = "Wir starten", after = ""))
            assertEquals(" Weiter geht's.", fit("Weiter geht's.", before = "Fertig.", after = ""))
            assertEquals("Hallo", fit("Hallo", before = "Text ", after = ""))
        }

        /**
         * "Regel.Keine Regel.": capital and no space is what a read gives that does not show
         * the previous sentence yet (why the field is read again when the recording ends).
         */
        @Test
        fun `capital and no space come from a stale read`() {
            assertEquals("Keine Regel.", fit("Keine Regel.", before = "", after = ""))
            assertEquals(" Keine Regel.", fit("Keine Regel.", before = "Leider auch keine Regel.", after = ""))
        }

        @Test
        fun `capitalizes at sentence start`() {
            assertEquals("Danke dir.", fit("danke dir.", before = "", after = ""))
            assertEquals("Danke dir.", fit("danke dir.", before = "Hallo Anna,\n", after = ""))
            assertEquals("Danke dir.", fit("danke dir.", before = "Gut so! ", after = ""))
        }

        @Test
        fun `keeps nouns and polite pronouns mid-sentence`() {
            assertEquals(" Montag passt.", fit("Montag passt.", before = "Ich glaube,", after = ""))
            assertEquals(" Sie kommen.", fit("Sie kommen.", before = "Ich hoffe,", after = ""))
            assertEquals(" I agree.", fit("I agree.", before = "Honestly,", after = ""))
            assertEquals(" API läuft.", fit("API läuft.", before = "Die", after = ""))
        }

        @Test
        fun `drops period where the sentence goes on`() {
            assertEquals("das Angebot", fit("Das Angebot.", before = "Ich schicke dir ", after = " morgen früh."))
            assertEquals("Ich komme", fit("Ich komme.", before = "", after = "."))
            assertEquals("Siehe Liste usw.", fit("Siehe Liste usw.", before = "", after = " weiter"))
        }

        @Test
        fun `adds space before following word`() {
            assertEquals("Hallo ", fit("Hallo", before = "", after = "Welt"))
            assertEquals("Hallo", fit("Hallo", before = "", after = " Welt"))
        }

        @Test
        fun `respects brackets quotes and dashes`() {
            assertEquals("Siehe oben", fit("Siehe oben", before = "(", after = ")"))
            assertEquals("Zitat", fit("Zitat", before = "Er sagte „", after = ""))
            assertEquals("Zitat", fit("Zitat", before = "Er sagte \"", after = ""))
            assertEquals(" Weiter", fit("Weiter", before = "\"Ende\"", after = ""))
            assertEquals(" und weiter", fit("Und weiter", before = "gut -", after = ""))
            assertEquals("Mail", fit("Mail", before = "E-", after = ""))
        }
    }

    // Written for the Klartext port: every rule and branch of InsertionFitter.swift.

    @Nested
    inner class Input {
        @Test
        fun `empty or blank dictation comes back unchanged`() {
            assertEquals("", fit("", before = "Hallo", after = "Welt"))
            assertEquals("  \n", fit("  \n", before = "Hallo", after = "Welt"))
        }

        @Test
        fun `surrounding whitespace of the dictation is trimmed`() {
            assertEquals("Hallo", fit("  Hallo \n", before = "", after = ""))
        }
    }

    @Nested
    inner class SentenceStart {
        @Test
        fun `after every sentence end mark`() {
            for (before in listOf("Gut.", "Gut!", "Gut?", "Na ja…")) {
                assertEquals(" Danke dir.", fit("danke dir.", before = before, after = ""), before)
            }
        }

        @Test
        fun `trailing spaces tabs and non-breaking spaces before the cursor are ignored`() {
            assertEquals("Danke.", fit("danke.", before = "Gut. \t", after = ""))
            assertEquals("Danke.", fit("danke.", before = "Gut. ", after = ""))
        }

        @Test
        fun `every line break starts a sentence`() {
            for (before in listOf("Hallo\n", "Hallo\r\n", "Hallo\r", "Hallo ", "Hallo\n  ")) {
                assertEquals("Danke.", fit("danke.", before = before, after = ""), before)
            }
        }

        @Test
        fun `umlauts and sharp s are capitalized`() {
            assertEquals("Über uns.", fit("über uns.", before = "", after = ""))
            assertEquals("Ärger.", fit("ärger.", before = "", after = ""))
        }

        @Test
        fun `a decomposed umlaut keeps its mark`() {
            assertEquals("Über uns.", fit("über uns.", before = "", after = ""))
        }

        @Test
        fun `text that does not start with a lowercase letter stays`() {
            assertEquals("3 Leute.", fit("3 Leute.", before = "", after = ""))
            assertEquals("„zitat“", fit("„zitat“", before = "", after = ""))
            assertEquals("Hallo.", fit("Hallo.", before = "", after = ""))
        }
    }

    @Nested
    inner class MidSentence {
        @Test
        fun `function words are lowercased after letters digits and inner punctuation`() {
            assertEquals(" und mehr", fit("Und mehr", before = "Wir starten", after = ""))
            assertEquals(" und mehr", fit("Und mehr", before = "Seite 3", after = ""))
            assertEquals(" und mehr", fit("Und mehr", before = "Erstens,", after = ""))
            assertEquals(" und mehr", fit("Und mehr", before = "Erstens;", after = ""))
            assertEquals(" und mehr", fit("Und mehr", before = "Erstens –", after = ""))
            assertEquals(" and more", fit("And more", before = "Bread", after = ""))
        }

        @Test
        fun `function words with umlauts and sharp s`() {
            assertEquals(" für dich", fit("Für dich", before = "Das ist", after = ""))
            assertEquals(" außerdem", fit("Außerdem", before = "Ja,", after = ""))
        }

        @Test
        fun `a decomposed function word is still recognised`() {
            assertEquals(" für dich", fit("Für dich", before = "Das ist", after = ""))
        }

        @Test
        fun `words in capitals or not on the list keep their case`() {
            assertEquals(" UND mehr", fit("UND mehr", before = "Wir starten", after = ""))
            assertEquals(" Ihr kommt", fit("Ihr kommt", before = "Ich hoffe,", after = ""))
            assertEquals(" Undank", fit("Undank", before = "So ein", after = ""))
        }

        @Test
        fun `other characters before the cursor change no case`() {
            assertEquals(" Und mehr", fit("Und mehr", before = "Liste:", after = ""))
            assertEquals(" und mehr", fit("und mehr", before = "Liste:", after = ""))
            assertEquals(" Und mehr", fit("Und mehr", before = "Super 🙂", after = ""))
        }
    }

    @Nested
    inner class SpaceBefore {
        @Test
        fun `no space when the cursor follows whitespace or nothing`() {
            assertEquals("Hallo", fit("Hallo", before = "Wir starten\n", after = ""))
            assertEquals("Hallo", fit("Hallo", before = "", after = ""))
            assertEquals("Hallo", fit("Hallo", before = "Gut. ", after = ""))
        }

        @Test
        fun `no space before closing punctuation`() {
            for (text in listOf(", oder?", ". Ende", "; weiter", ": so", "! Ja", "? Nein", ") weiter", "] weiter", "} weiter", "… ja")) {
                assertEquals(text, fit(text, before = "Gut", after = ""), text)
            }
        }

        @Test
        fun `no space after opening brackets and prefixes`() {
            for (before in listOf("Siehe (", "Liste [", "Code {", "Er sagte „", "Er sagte ‚", "Mail an @", "Tag #", "snake_")) {
                assertEquals("anna", fit("anna", before = before, after = ""), before)
            }
        }

        @Test
        fun `a dash or slash joins unless it stands alone`() {
            assertEquals("Mail", fit("Mail", before = "E-", after = ""))
            assertEquals("oder", fit("oder", before = "und/", after = ""))
            assertEquals("Ende", fit("Ende", before = "Anfang–", after = ""))
            assertEquals(" oder", fit("oder", before = "a /", after = ""))
            assertEquals(" oder", fit("oder", before = "-", after = ""))
            assertEquals(" oder", fit("oder", before = "(-", after = ""))
        }

        @Test
        fun `a quote after a word closes and wants a space, a standalone quote opens`() {
            for (quote in listOf("\"", "'", "“", "‘", "«", "»")) {
                assertEquals(" weiter", fit("weiter", before = "Ende$quote", after = ""), quote)
                assertEquals("Zitat", fit("Zitat", before = "Er sagte $quote", after = ""), quote)
                assertEquals("Zitat", fit("Zitat", before = quote, after = ""), quote)
                assertEquals("Zitat", fit("Zitat", before = "($quote", after = ""), quote)
            }
        }
    }

    @Nested
    inner class After {
        @Test
        fun `period is dropped before any punctuation`() {
            for (next in listOf(".", ",", ";", ":", "!", "?")) {
                assertEquals("Ich komme", fit("Ich komme.", before = "", after = next), next)
            }
        }

        @Test
        fun `period is dropped when a lowercase word follows on the line`() {
            assertEquals("Das Angebot", fit("Das Angebot.", before = "", after = "\t morgen"))
            // Dropped and spaced at once.
            assertEquals("Das Angebot ", fit("Das Angebot.", before = "", after = "morgen"))
        }

        @Test
        fun `period stays before a capital, a line break or nothing`() {
            assertEquals("Das Angebot.", fit("Das Angebot.", before = "", after = " Morgen"))
            assertEquals("Das Angebot.", fit("Das Angebot.", before = "", after = "\nmorgen"))
            assertEquals("Das Angebot.", fit("Das Angebot.", before = "", after = "   "))
            assertEquals("Das Angebot.", fit("Das Angebot.", before = "", after = ""))
        }

        @Test
        fun `period stays after short words and non-letters`() {
            assertEquals("Hallo du.", fit("Hallo du.", before = "", after = " und"))
            assertEquals("Siehe z. B.", fit("Siehe z. B.", before = "", after = " hier"))
            assertEquals("Nr. 4.", fit("Nr. 4.", before = "", after = " weiter"))
            assertEquals("Gut!", fit("Gut!", before = "", after = " weiter"))
        }

        @Test
        fun `a space separates a following word, number, quote or bracket`() {
            assertEquals("Hallo ", fit("Hallo", before = "", after = "Welt"))
            assertEquals("Hallo ", fit("Hallo", before = "", after = "über"))
            assertEquals("Seite ", fit("Seite", before = "", after = "3"))
            assertEquals("Er sagte ", fit("Er sagte", before = "", after = "„Hallo“"))
            assertEquals("Siehe ", fit("Siehe", before = "", after = "(oben)"))
        }

        @Test
        fun `no space before punctuation, closing marks or emoji`() {
            assertEquals("Hallo", fit("Hallo", before = "", after = ","))
            assertEquals("Hallo", fit("Hallo", before = "", after = ")"))
            assertEquals("Hallo", fit("Hallo", before = "", after = "“"))
            assertEquals("Hallo", fit("Hallo", before = "", after = "🙂"))
        }
    }
}
