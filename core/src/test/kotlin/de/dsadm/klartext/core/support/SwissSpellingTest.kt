package de.dsadm.klartext.core.support

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.util.Locale

class SwissSpellingTest {
    private val apostrophe = "’"

    private fun assertUnchanged(sentences: List<String>) {
        for (sentence in sentences) {
            assertEquals(sentence, SwissSpelling.apply(sentence))
        }
    }

    /**
     * Adapted: Swift builds `Locale(identifier:)` from macOS identifiers such as "de_DE@rg=chzzzz".
     * `java.util.Locale` does not parse that form; the same locale is the BCP 47 tag
     * "de-DE-u-rg-chzzzz", which keeps the region override as a Unicode extension.
     */
    private fun appleLocale(identifier: String): Locale =
        Locale.forLanguageTag(identifier.replace("@rg=", "-u-rg-").replace('_', '-'))

    // Rules

    @Test
    fun `sharp s`() {
        assertEquals("Die Strasse ist gross.", SwissSpelling.apply("Die Straße ist groß."))
        assertEquals("STRASSE", SwissSpelling.apply("STRAẞE"))
    }

    @Test
    fun `numbers from five digits get an apostrophe`() {
        assertEquals("von 12${apostrophe}500 Leuten", SwissSpelling.apply("von 12.500 Leuten"))
        assertEquals(
            "Das kostet 1${apostrophe}250${apostrophe}000 Franken.",
            SwissSpelling.apply("Das kostet 1.250.000 Franken."),
        )
        assertEquals("12${apostrophe}500 Stück", SwissSpelling.apply("12 500 Stück"))
        assertEquals("Budget von 12${apostrophe}500 Franken", SwissSpelling.apply("Budget von 12'500 Franken"))
    }

    @Test
    fun `four digit numbers stay together`() {
        assertEquals("1000 und 1000 Leute", SwissSpelling.apply("1000 und 1.000 Leute"))
        assertEquals("CHF 1200", SwissSpelling.apply("CHF 1200"))
    }

    @Test
    fun `amounts without separators`() {
        assertEquals("CHF 12${apostrophe}500", SwissSpelling.apply("CHF 12500"))
        assertEquals("12${apostrophe}500 Franken", SwissSpelling.apply("12500 Franken"))
        assertEquals(
            "Euro 50${apostrophe}000 nach Europa 50000",
            SwissSpelling.apply("Euro 50000 nach Europa 50000"),
        )
        // Models group with plain spaces; next to a currency that is an amount.
        assertEquals("für 1${apostrophe}250${apostrophe}000 Euro", SwissSpelling.apply("für 1 250 000 Euro"))
        assertEquals("CHF 12${apostrophe}500", SwissSpelling.apply("CHF 12 500"))
        assertEquals("1250.50 Franken", SwissSpelling.apply("1 250,50 Franken"))
        assertUnchanged(listOf("Wir waren 12 500 Meter weit", "PLZ 8001 und 3 Franken"))
    }

    @Test
    fun `amounts get a decimal point in any currency`() {
        val amounts = listOf(
            "CHF 23,50" to "CHF 23.50",
            "Fr. 23,50" to "Fr. 23.50",
            "€ 23,40" to "€ 23.40",
            "$ 23,50" to "$ 23.50",
            "23,50 Franken" to "23.50 Franken",
            "23,40 Euro" to "23.40 Euro",
            "23,50 USD" to "23.50 USD",
            "Fr. 20,–" to "Fr. 20.–",
            "CHF 12500,50" to "CHF 12${apostrophe}500.50",
            "12.500,50 Franken" to "12${apostrophe}500.50 Franken",
            "1.250,50 Franken" to "1250.50 Franken",
        )
        for ((input, expected) in amounts) {
            assertEquals(expected, SwissSpelling.apply(input))
        }
    }

    /** Federal Chancellery, Schreibweisungen Rz. 514, 541, 544: these keep the comma. */
    @Test
    fun `decimal comma stays outside amounts`() {
        assertUnchanged(
            listOf(
                "3,5 Prozent und 88,5 m",
                "4,16 Millionen Franken",
                "4,16 Mio. CHF",
                "CHF 4,16 Mio.",
                "0,13 Rappen",
                "22,5 Rp.",
                "12,5 Cent",
                "20,– Franken",
            ),
        )
    }

    @Test
    fun `quotation marks`() {
        assertEquals("Er sagte «Hallo» und ‹ja›.", SwissSpelling.apply("Er sagte „Hallo“ und ‚ja‘."))
        assertEquals("Er sagte «Hallo zusammen» laut.", SwissSpelling.apply("Er sagte \"Hallo zusammen\" laut."))
        assertEquals("Das Modell schrieb «Test» hier.", SwissSpelling.apply("Das Modell schrieb “Test” hier."))
        assertUnchanged(listOf("Ein 27\" Monitor"))
    }

    // Exceptions

    @Test
    fun `years times and dates stay`() {
        assertUnchanged(listOf("Im Jahr 2026 um 12.30 Uhr am 01.11.2026 und am 1.11.2026"))
    }

    @Test
    fun `postcodes stay`() {
        assertUnchanged(listOf("8001 Zürich und 80331 München", "PLZ 9490 Vaduz"))
    }

    @Test
    fun `phone numbers stay`() {
        assertUnchanged(listOf("Tel. +41 44 668 18 00, 044 668 18 00, 044.668.18.00 oder 0441234567"))
    }

    @Test
    fun `version numbers stay`() {
        assertUnchanged(listOf("Version 2.100.3 ist da", "0.250 Liter"))
    }

    @Test
    fun `account numbers stay`() {
        assertUnchanged(
            listOf(
                "IBAN CH93 0076 2011 6238 5295 7",
                "IBAN DE89 3704 0044 0532 0130 00",
                "AHV 756.1234.5678.97",
                "Konto 235.123.456",
                "Kontonummer: 235.123.456",
                "Konto-Nr. 235.123.456",
                "Kundennummer 100.200.300",
                "Postkonto 80-2-2",
            ),
        )
    }

    @Test
    fun `English keeps numbers and quotes`() {
        assertUnchanged(listOf("We sold 1.250 units and he said \"great\" to the whole team today."))
    }

    // Germany and Austria stay exactly as they are

    @Test
    fun `German and Austrian text stays exactly`() {
        // The TranscriptPostProcessor part of the Swift test is in
        // `post processor keeps German and Austrian text exactly` below.
        for (variant in listOf(GermanVariant.AUTOMATIC, GermanVariant.STANDARD)) {
            assertFalse(variant.isSwiss(systemIsSwiss = false))
        }
        assertFalse(GermanVariant.isSwiss(locale = appleLocale("de_DE"), preferredLanguages = listOf("de-DE")))
        assertFalse(GermanVariant.isSwiss(locale = appleLocale("de_AT"), preferredLanguages = listOf("de-AT")))
        assertEquals("Anweisung", SwissSpelling.addingRules(to = "Anweisung", isSwiss = false))
    }

    @Disabled("TranscriptPostProcessor is not part of this port (lives in another package, ported separately)")
    @Test
    fun `post processor keeps German and Austrian text exactly`() {
        // Swift:
        // let text = "Die Straße kostet 1.250.000 Euro, CHF 23,50 und „heute“ sagt er ‚ja‘."
        // let processor = TranscriptPostProcessor(correctCustomTerms: false, removeFillerWords: false)
        // XCTAssertEqual(processor.process(text), text)
    }

    @Disabled("TranscriptPostProcessor is not part of this port (lives in another package, ported separately)")
    @Test
    fun `post processor ends with the Swiss step`() {
        // Swift:
        // var processor = TranscriptPostProcessor(correctCustomTerms: false, removeFillerWords: false)
        // processor.swissSpelling = true
        // XCTAssertEqual(processor.process("Die Straße ist groß."), "Die Strasse ist gross.")
    }

    @Test
    fun `writing modes get the Swiss rules`() {
        assertTrue(SwissSpelling.addingRules(to = "Anweisung", isSwiss = true).endsWith(SwissSpelling.modelInstruction))
        val rules = SwissSpelling.modelInstruction
        assertTrue(rules.contains("Liechtenstein"))
        // A model once answered in Italian first: the spelling must not read as a language.
        assertTrue(rules.contains("Die Sprache bleibt"))
        // Amounts as pairs that keep their currency; examples all in Franken made "Euro" Franken.
        assertTrue(rules.contains("CHF 23,50 → CHF 23.50"))
        assertTrue(rules.contains("23,40 Euro → 23.40 Euro"))
        assertTrue(rules.contains("Euro bleibt Euro"))
        // Only quantities and amounts are grouped; `apply` cannot undo "80’331 München".
        assertTrue(rules.contains("Postleitzahlen"))
        assertTrue(rules.contains("(80331 München)"))
        // Swiss words stay; they are not asked for ("Fahrrad" stays "Fahrrad").
        assertTrue(rules.contains("Lass sie stehen"))
        assertFalse(rules.contains("wird Velo"))
    }

    @Test
    fun `meeting summary gets the Swiss step`() {
        val summary = """
            Zusammenfassung
            Die Strasse vor dem Schulhaus wird für 12.500 Franken saniert, der Parkplatz kostet CHF 4,50.

            To-dos
            - Anna: Offerte für das „Velo-Projekt“ einholen (bis Freitag)
        """.trimIndent()
        assertEquals(
            """
                Zusammenfassung
                Die Strasse vor dem Schulhaus wird für 12${apostrophe}500 Franken saniert, der Parkplatz kostet CHF 4.50.

                To-dos
                - Anna: Offerte für das «Velo-Projekt» einholen (bis Freitag)
            """.trimIndent(),
            SwissSpelling.apply(summary.replace("Strasse", "Straße")),
        )
        assertUnchanged(
            listOf(
                "Summary\nThe school road is renovated for 12.500 francs and we said \"fine\" to it.\n\nTo-dos\n- Anna: get the offer (by Friday)",
            ),
        )
    }

    // Automatisch: region and language of the system

    /** The AppleLocale values macOS stores, with the first preferred language. */
    @Test
    fun `setups Automatisch covers`() {
        data class Setup(val locale: String, val languages: List<String>, val swiss: Boolean)
        val setups = listOf(
            Setup("de_CH", listOf("de-CH"), true), // Region Schweiz, Deutsch (Schweiz)
            Setup("de_CH", listOf("de"), true), // Region Schweiz, Deutsch
            Setup("en_CH", listOf("en-CH"), true), // Region Schweiz, English
            Setup("fr_CH", listOf("fr-CH"), true), // Region Schweiz, Français
            Setup("de_DE@rg=chzzzz", listOf("de"), true), // Region Schweiz, set apart from the language
            Setup("en_US@rg=chzzzz", listOf("en-US"), true),
            Setup("de_DE", listOf("de-CH", "en"), true), // Region Deutschland, Deutsch (Schweiz) first
            Setup("de_LI", listOf("de"), true), // Liechtenstein
            Setup("de_DE", listOf("de-LI"), true),
            Setup("de_DE", listOf("gsw"), true),
            Setup("de_DE", listOf("de-DE"), false), // Deutschland
            Setup("de_AT", listOf("de-AT"), false), // Österreich
            Setup("de_DE", listOf("de", "de-CH"), false), // only the first language counts
            Setup("de_CH@rg=dezzzz", listOf("de"), false), // region set to Deutschland
            Setup("de_DE", listOf("fr-CH"), false), // French (Switzerland) on a German Mac
        )
        for (setup in setups) {
            assertEquals(
                setup.swiss,
                GermanVariant.isSwiss(locale = appleLocale(setup.locale), preferredLanguages = setup.languages),
                "${setup.locale} ${setup.languages}",
            )
        }
    }

    @Test
    fun `automatic follows the system`() {
        assertTrue(GermanVariant.AUTOMATIC.isSwiss(systemIsSwiss = true))
        assertFalse(GermanVariant.AUTOMATIC.isSwiss(systemIsSwiss = false))
        assertTrue(GermanVariant.SWISS.isSwiss(systemIsSwiss = false))
        assertFalse(GermanVariant.STANDARD.isSwiss(systemIsSwiss = true))
    }

    @Test
    fun labels() {
        assertEquals("Automatisch (Schweiz)", GermanVariant.AUTOMATIC.label(systemIsSwiss = true))
        assertEquals("Automatisch (Deutsch)", GermanVariant.AUTOMATIC.label(systemIsSwiss = false))
        assertEquals("Deutsch", GermanVariant.STANDARD.label(systemIsSwiss = true))
        assertEquals("Deutsch (Schweiz)", GermanVariant.SWISS.label(systemIsSwiss = false))
    }

    @Test
    fun `default is automatic`() {
        assertEquals(GermanVariant.AUTOMATIC, GermanVariant.current)
        val decoded = Json.decodeFromString<List<GermanVariant>>("""["automatic","standard","swiss"]""")
        assertEquals(listOf(GermanVariant.AUTOMATIC, GermanVariant.STANDARD, GermanVariant.SWISS), decoded)
    }
}
