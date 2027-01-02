package de.dsadm.klartext.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.system.measureTimeMillis

class TranscriptPostProcessorTest {
    private val terms = listOf("Blackboat", "HubSpot", "Claude", "Copper", "iPhone", "n8n", "Jamf", "Magnussen")
    private val dictionary = setOf("cloud", "blackbox", "jam")
    private val threshold = TranscriptPostProcessor().correctionThreshold

    private fun processor(correct: Boolean = true, removeFillers: Boolean = true) = TranscriptPostProcessor(
        customTerms = terms,
        correctCustomTerms = correct,
        removeFillerWords = removeFillers,
        language = "de",
        isDictionaryWord = { dictionary.contains(it.lowercase()) },
    )

    // Automatic language

    @Test
    fun `automatic language formats amounts in short German dictations`() {
        val p = processor().copy(language = TranscriptPostProcessor.automaticLanguage)
        assertEquals("Peter will an Weihnachten 20 Euro.", p.process("Peter will an Weihnachten zwanzig Euro."))
    }

    @Test
    fun `automatic language resolves German for times and fillers`() {
        val p = processor().copy(language = TranscriptPostProcessor.automaticLanguage)
        // German dictation: "16 Uhr 45" becomes a time, the German filler "ähm" goes.
        assertEquals(
            "Der Slot ist von 16:45 bis 17:05 Uhr.",
            p.process("Der Slot ist ähm von 16 Uhr 45 bis 17 Uhr 5."),
        )
    }

    @Test
    fun `automatic language keeps English untouched by German steps`() {
        val p = processor().copy(language = TranscriptPostProcessor.automaticLanguage)
        // English dictation: the English filler "um" goes, which the German setting keeps.
        assertEquals(
            "Okay let us meet tomorrow at the office.",
            p.process("Okay um let us meet tomorrow at the office."),
        )
        assertEquals(
            "Okay um let us meet tomorrow at the office.",
            processor().process("Okay um let us meet tomorrow at the office."),
        )
    }

    @Test
    fun `resolved language passes settings through`() {
        assertEquals("de", TranscriptPostProcessor.resolvedLanguage("de", "hello world"))
        assertEquals("de", TranscriptPostProcessor.resolvedLanguage("auto", "Wir treffen uns morgen im Büro."))
        assertEquals("en", TranscriptPostProcessor.resolvedLanguage("auto", "Let us meet tomorrow at the office."))
        assertEquals("de", TranscriptPostProcessor.resolvedLanguage("auto", "ok"))
        // Other languages have no rules of their own and count as German.
        assertEquals("de", TranscriptPostProcessor.resolvedLanguage("auto", "Nous nous voyons demain au bureau."))
    }

    // E-mail addresses

    @Test
    fun `email addresses`() {
        // A dictation that is only an address stays lowercase.
        assertEquals("test@outlook.com", TranscriptPostProcessor().process("Test at outlook.com"))
        // A similar custom term never changes a part of an address.
        val processor = TranscriptPostProcessor(customTerms = listOf("Meyer", "Firmo"))
        assertEquals(
            "Schreib an meier@firma.de, danke Meyer.",
            processor.process("Schreib an meier at firma punkt de, danke Meier."),
        )
    }

    // Custom terms

    @Test
    fun `merges multi word artifacts`() {
        assertEquals("Die Kontakte liegen in HubSpot.", processor().process("Die Kontakte liegen in Hub Spot."))
        assertEquals("Das ist Blackboat.", processor().process("Das ist Black Boat."))
        assertEquals("Prüf n8n bitte.", processor().process("Prüf n 8 n bitte."))
    }

    @Test
    fun `does not merge across punctuation`() {
        assertEquals("Erst Black, dann Boat.", processor().process("Erst Black, dann Boat."))
        assertEquals("Das war Black. Boat kommt später.", processor().process("Das war Black. Boat kommt später."))
    }

    @Test
    fun `fixes misheard single words`() {
        assertEquals("Frag mal Claude.", processor().process("Frag mal Clawd."))
        assertEquals("Copper ist offen", processor().process("Kopper ist offen"))
        assertEquals("Magnussen kommt", processor().process("Magnusen kommt"))
    }

    @Test
    fun `keeps real dictionary words`() {
        assertEquals("Das liegt in der Cloud.", processor().process("Das liegt in der Cloud."))
        assertEquals("Die Blackbox bleibt.", processor().process("Die Blackbox bleibt."))
    }

    @Test
    fun `uses configured spelling`() {
        assertEquals("Schick das ans iPhone.", processor().process("Schick das ans iphone."))
        assertEquals("Blackboat rockt", processor().process("blackboat rockt"))
    }

    @Test
    fun `correction can be disabled`() {
        assertEquals("Frag mal Clawd.", processor(correct = false).process("Frag mal Clawd."))
    }

    @Test
    fun `leaves text without matches untouched`() {
        val text = "Zeile eins\nZeile zwei"
        assertEquals(text, processor().process(text))
    }

    @Test
    fun `matches spoken digits in terms`() {
        assertEquals("Den Workflow baue ich in n8n.", processor().process("Den Workflow baue ich in n acht n."))
        assertEquals("Läuft das in n8n?", processor().process("Läuft das in N Acht N?"))
        assertEquals("Ich nehme n8n dafür.", processor().process("Ich nehme n eight n dafür."))
    }

    @Test
    fun `keeps short and common words`() {
        assertEquals("Ja, das passt.", processor().process("Ja, das passt."))
        assertEquals("Wir sehen uns am Montag.", processor().process("Wir sehen uns am Montag."))
        assertEquals("Mach bitte eine Kopie davon.", processor().process("Mach bitte eine Kopie davon."))
        assertEquals("Der Jam gestern war gut.", processor().process("Der Jam gestern war gut."))
        assertEquals("Die Koffer sind gepackt.", processor().process("Die Koffer sind gepackt."))
        assertEquals("Ist das Klo da hinten?", processor().process("Ist das Klo da hinten?"))
    }

    @Test
    fun `keeps other words built on a term`() {
        // A name of its own, and the term with a genitive ending.
        assertEquals("Ich treffe Magnus morgen.", processor().process("Ich treffe Magnus morgen."))
        assertEquals("Magnussens Vorschlag steht.", processor().process("Magnussens Vorschlag steht."))
        // The word in front is not swallowed into the term.
        assertEquals("Leg das in Hubspott an.", processor().process("Leg das in Hubspott an."))
    }

    @Test
    fun `fuzzy matches skip known words`() {
        var processor = processor().copy(isDictionaryWord = { it.lowercase() in listOf("blackboard", "hab", "spot") })
        // Written as one, "Black Board" is a word; "Hab" and "Spot" are words each.
        assertEquals("Schreib es an das Black Board.", processor.process("Schreib es an das Black Board."))
        assertEquals("Leg das in Hab Spot an.", processor.process("Leg das in Hab Spot an."))

        processor = processor.copy(isDictionaryWord = { false })
        assertEquals("Schreib es an das Blackboat.", processor.process("Schreib es an das Black Board."))
        assertEquals("Leg das in HubSpot an.", processor.process("Leg das in Hab Spot an."))
    }

    @Test
    fun `does not join across line breaks`() {
        assertEquals("Das ist Black\nBoat", processor().process("Das ist Black\nBoat"))
    }

    @Test
    fun `keeps whitespace around corrections`() {
        assertEquals("Zeile eins\nFrag Claude", processor().process("Zeile eins\nFrag Clawd"))
        assertEquals(
            "Erste Zeile\n\n  Frag  Claude\tund  Copper.\n",
            TranscriptPostProcessor.applyCustomTerms(
                "Erste Zeile\n\n  Frag  Clawd\tund  Kopper.\n",
                customTerms = terms,
                threshold = threshold,
            ),
        )
    }

    @Test
    fun `keeps punctuation around corrections`() {
        assertEquals("Frag (iPhone) und \"Claude\"!", processor().process("Frag (iphone) und \"Clawd\"!"))
    }

    @Test
    fun `handles umlauts and sharp s`() {
        val processor = TranscriptPostProcessor(
            customTerms = listOf("Müller", "Strauß"),
            isDictionaryWord = { it.lowercase() == "straße" },
        )
        assertEquals("Grüße an Frau Müller, bis bald.", processor.process("Grüße an Frau Müler, bis bald."))
        assertEquals("Herr Müller kommt.", processor.process("Herr MUELLER kommt."))
        assertEquals("Familie Strauß zahlt.", processor.process("Familie Strauss zahlt."))
        // Close to the term, but a real word.
        assertEquals("Die Straße bleibt.", processor.process("Die Straße bleibt."))
    }

    @Test
    fun `prefers longer span on equal scores`() {
        assertEquals(
            "Leg es in HubSpot ab.",
            TranscriptPostProcessor.applyCustomTerms(
                "Leg es in hub spot ab.",
                customTerms = listOf("Hub", "HubSpot"),
                threshold = threshold,
            ),
        )
    }

    @Test
    fun `prefers closest term`() {
        assertEquals(
            "Frag Claude.",
            TranscriptPostProcessor.applyCustomTerms(
                "Frag Clawd.",
                customTerms = listOf("Claudia", "Claude"),
                threshold = threshold,
            ),
        )
    }

    @Test
    fun `digits are never guessed`() {
        assertEquals(
            "Siehe Projekt7.",
            TranscriptPostProcessor.applyCustomTerms("Siehe Projekt7.", customTerms = listOf("Projekt8"), threshold = threshold),
        )
    }

    @Test
    fun `long transcript with many terms is fast`() {
        val sentence = "Ich habe mit Clawd gestern über den Export in Hub Spot gesprochen, und Kopper ist offen. " +
            "Wir treffen uns um zehn Uhr bei Magnusen im Büro, danach baue ich den Workflow " +
            "in n acht n und schicke dir die Zusammenfassung aufs iphone."
        val corrected = "Ich habe mit Claude gestern über den Export in HubSpot gesprochen, und Copper ist offen. " +
            "Wir treffen uns um zehn Uhr bei Magnussen im Büro, danach baue ich den Workflow " +
            "in n8n und schicke dir die Zusammenfassung aufs iPhone."
        val sentenceWords = sentence.split(" ")
        val text = (0 until 2_000).joinToString(" ") { sentenceWords[it % sentenceWords.size] }

        // 100 terms: the usual ones plus made-up names.
        val syllables = listOf("ka", "lo", "mir", "ten", "dra", "vos", "bel", "quin", "sto", "ra", "pex", "ul", "fen")
        val count = syllables.size
        val madeUp = (0 until 100 - terms.size).map { index ->
            (syllables[index % count] + syllables[(index / count + 5) % count] + syllables[(index * 7 + 3) % count])
                .replaceFirstChar { it.uppercase() }
        }
        val manyTerms = terms + madeUp
        assertEquals(100, manyTerms.toSet().size)
        // Like the app's dictionary: the regular words are known, the misheard ones are not.
        val misheard = setOf("clawd", "kopper", "magnusen")
        val punctuation = Regex("""\p{P}""")
        val known = sentenceWords.map { word -> word.lowercase().trim { punctuation.matches(it.toString()) } }.toSet() - misheard

        var result = ""
        val elapsed = measureTimeMillis {
            result = TranscriptPostProcessor.applyCustomTerms(
                text,
                customTerms = manyTerms,
                threshold = threshold,
                isDictionaryWord = { known.contains(it.lowercase()) },
            )
        }
        assertTrue(result.startsWith(corrected), result.take(300))
        // The Swift test allows 5 s for an unoptimized build; quadratic matching would take
        // far longer. The JVM test run has no warm-up, so it gets the same budget.
        assertTrue(elapsed < 5_000, "took $elapsed ms")
    }

    // Replacements

    @Test
    fun `applies replacements`() {
        val processor = processor().copy(
            replacements = listOf(
                TermReplacement(spoken = "en acht en", written = "n8n"),
                TermReplacement(spoken = "Nodemation", written = "n8n"),
            ),
        )
        assertEquals("Das läuft in n8n.", processor.process("Das läuft in en acht en."))
        assertEquals("Das läuft in n8n, oder?", processor.process("Das läuft in En-Acht-En, oder?"))
        assertEquals("n8n ist offen", processor.process("nodemation ist offen"))
    }

    @Test
    fun `replacements match whole words only`() {
        val processor = processor().copy(replacements = listOf(TermReplacement(spoken = "kai", written = "KI")))
        assertEquals("KI fragt die KI.", processor.process("Kai fragt die kai."))
        assertEquals("Kaiser bleibt Kaiser.", processor.process("Kaiser bleibt Kaiser."))
    }

    @Test
    fun `replacements work with correction disabled`() {
        val processor = processor(correct = false)
            .copy(replacements = listOf(TermReplacement(spoken = "en acht en", written = "n8n")))
        assertEquals("in n8n", processor.process("in en acht en"))
    }

    // Filler words

    @Test
    fun `removes German fillers`() {
        assertEquals(
            "Ich schreibe dir wegen, dem Export.",
            processor().process("Äh, ich schreibe dir wegen, ähm, dem Export."),
        )
        assertEquals("Also, um 10 Uhr passt.", processor().process("Also, äh, um 10 Uhr passt."))
        assertEquals("Das stimmt.", processor().process("Das stimmt hmm."))
        assertEquals("Okay.", processor().process("Ähm. Okay."))
    }

    @Test
    fun `keeps real words that look like fillers`() {
        // "um" is a German preposition and must survive.
        assertEquals("Wir treffen uns um 10 Uhr.", processor().process("Wir treffen uns um 10 Uhr."))
        assertEquals("Ähnlich wie ähnlich.", processor().process("Ähnlich wie ähnlich."))
    }

    @Test
    fun `filler removal can be disabled`() {
        assertEquals("Äh, ja.", processor(removeFillers = false).process("Äh, ja."))
    }

    @Test
    fun `collapses stutters`() {
        assertEquals("ich glaube das", processor().process("ich ich ich ich glaube das"))
        assertEquals("das das ist gut", processor().process("das das ist gut"))
    }

    @Test
    fun `only fillers results in empty text`() {
        assertEquals("", processor().process("Ähm, äh."))
    }

    @Test
    fun `removes stretched fillers but keeps words`() {
        assertEquals("Das ist eh egal.", processor().process("Ähhhm, HMMM, das ist eh egal."))
        assertEquals("Mhm, passt.", processor().process("Mhm, passt."))
    }

    @Test
    fun `filler lists depend on language`() {
        var processor = processor()
        processor = processor.copy(language = "en-US")
        assertEquals("We meet at ten, maybe.", processor.process("Um, we meet at ten, uh, maybe."))
        processor = processor.copy(language = "de_DE")
        assertEquals("Um zehn, passt.", processor.process("Ähm, um zehn, äh, passt."))
        // Other languages only lose sounds that are no word anywhere.
        processor = processor.copy(language = "pt")
        assertEquals("Uh, um café.", processor.process("Hmm, uh, um café."))
    }

    @Test
    fun `stutters keep first word and last punctuation`() {
        assertEquals("Gut. Ich glaube schon.", processor().process("Gut. Ich, ich, ich glaube schon."))
        assertEquals("Das war es.", processor().process("Das war es es es."))
    }

    @Test
    fun `lists that differ only in their digits are no stutter`() {
        for (text in listOf("Die Zahlen für Q1, Q2, Q3 und Q4 fehlen noch.", "Wir laufen 5km, 10km, 20km.", "A1, A2, A3", "3 3 3")) {
            assertEquals(text, TranscriptPostProcessor.collapseStutters(text))
        }
        assertEquals("Q1 fehlt", TranscriptPostProcessor.collapseStutters("Q1 Q1 Q1 fehlt"))
    }

    @Test
    fun `stutters keep deliberate repetition`() {
        assertEquals("Nein. Nein. Nein.", processor().process("Nein. Nein. Nein."))
        assertEquals("Es kostet 10 10 10 Euro.", processor().process("Es kostet 10 10 10 Euro."))
        assertEquals("das das ist gut", TranscriptPostProcessor.collapseStutters("das das ist gut"))
    }

    // Building blocks

    @Test
    fun `cologne phonetics reference examples`() {
        assertEquals("65752682", TranscriptPostProcessor.colognePhonetics("Müller-Lüdenscheidt"))
        assertEquals("3412", TranscriptPostProcessor.colognePhonetics("Wikipedia"))
        assertEquals("17863", TranscriptPostProcessor.colognePhonetics("Breschnew"))
    }

    @Test
    fun `cologne phonetics groups similar sounds`() {
        val code = TranscriptPostProcessor::colognePhonetics
        assertEquals(code("Copper"), code("Kopper"))
        assertEquals(code("Mayr"), code("Meier"))
        assertEquals(code("Filip"), code("Philipp"))
        assertEquals(code("Mueller"), code("Müller"))
        // C is hard at the start before a, soft before e and after s; x is "ks".
        assertEquals("475", code("Carl"))
        assertEquals("85", code("Celle"))
        assertEquals("862", code("Schmidt"))
        assertEquals("4837", code("Xaver"))
    }

    @Test
    fun `edit distance counts neighbour swaps once`() {
        assertEquals(3, TranscriptPostProcessor.editDistance("kitten", "sitting"))
        assertEquals(1, TranscriptPostProcessor.editDistance("ab", "ba"))
        assertEquals(2, TranscriptPostProcessor.editDistance("Clawd", "Claude"))
        assertEquals(3, TranscriptPostProcessor.editDistance("", "abc"))
        assertEquals(0, TranscriptPostProcessor.editDistance("Müller", "Müller"))
        assertEquals(1, TranscriptPostProcessor.editDistance("Müller", "Muller"))
    }

    @Test
    fun `spelling and sound similarity`() {
        assertEquals(1.0, TranscriptPostProcessor.spellingSimilarity("Müller", "MUELLER"))
        assertEquals(5.0 / 6, TranscriptPostProcessor.spellingSimilarity("Kopper", "Copper"), 1e-9)
        assertEquals(1.0, TranscriptPostProcessor.soundSimilarity("Kopper", "Copper"))
        // "aw" before a consonant is a vowel, as in English.
        assertEquals(1.0, TranscriptPostProcessor.soundSimilarity("Clawd", "Claude"))
        assertEquals(2.0 / 3, TranscriptPostProcessor.soundSimilarity("glaube", "Claude"), 1e-9)
    }

    @Test
    fun `term similarity scale`() {
        val similarity = TranscriptPostProcessor::termSimilarity
        assertEquals(1.0, similarity("Hub Spot", "HubSpot"))
        assertEquals(1.0, similarity("MUELLER", "Müller"))
        assertEquals(1.0, similarity("n acht n", "n8n"))
        assertEquals(1.0, similarity("N eight N", "n8n"))
        assertEquals(0.0, similarity("Jams", "Jamf"), "too short to guess")
        assertEquals(0.0, similarity("Projekt7", "Projekt8"), "digits are never fuzzy")
        assertEquals(0.0, similarity("Magnus", "Magnussen"), "only the start of the term")
        assertEquals(0.0, similarity("Magnussens", "Magnussen"), "the term plus an ending")
        assertEquals(0.0, similarity("Hopper", "Copper"), "another first sound")
        assertEquals(0.0, similarity("in Hubspott", "HubSpot"), "another first letter")
        assertTrue(similarity("Claud", "Claude") > threshold, "one missing letter is fine")
    }

    @Test
    fun `threshold leaves margin on both sides`() {
        val misheard = listOf(
            "Clawd" to "Claude", "Kopper" to "Copper", "Magnusen" to "Magnussen", "Müler" to "Müller",
            "Hab Spot" to "HubSpot",
        )
        for ((heard, term) in misheard) {
            assertTrue(TranscriptPostProcessor.termSimilarity(heard, term) >= threshold + 0.05, "$heard -> $term")
        }
        val otherWords = listOf(
            "glaube" to "Claude", "Klause" to "Claude", "Klo da" to "Claude", "Kopie" to "Copper",
            "Koffer" to "Copper",
        )
        for ((heard, term) in otherWords) {
            assertTrue(TranscriptPostProcessor.termSimilarity(heard, term) <= threshold - 0.05, "$heard -> $term")
        }
    }

    // What Parakeet hands over, run through the keyboard's settings (language "auto").
    @Test
    fun `parakeet output with automatic language`() {
        val processor = TranscriptPostProcessor(language = TranscriptPostProcessor.automaticLanguage)
        assertEquals("9:30 Uhr.", processor.process("Neun Uhr dreißig."))
        assertEquals("max.muster@beispiel.de.", processor.process("Max, Punkt, Muster, at, Beispiel, Punkt, de."))
        assertEquals("Schreib an max.muster@beispiel.de", processor.process("Schreib an Max Punkt Muster at Beispiel Punkt de"))
    }
}
