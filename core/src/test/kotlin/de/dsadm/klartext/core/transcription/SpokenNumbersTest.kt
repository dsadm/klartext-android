package de.dsadm.klartext.core.transcription

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

class SpokenNumbersTest {
    private fun format(text: String, language: String = "de"): String = SpokenNumbers.format(text, language = language)

    private fun check(vararg cases: Pair<String, String>) {
        for ((input, expected) in cases) {
            assertEquals(expected, format(input), "input: $input")
        }
    }

    // Compounds with hundert and tausend

    @Test
    fun `the reported example`() {
        assertEquals("Das kostet 12500 Franken.", format("Das kostet zwölftausendfünfhundert Franken."))
    }

    @Test
    fun `compounds with hundert and tausend`() {
        check(
            "dreihundertzwanzig" to "320",
            "Es sind dreihundertzwanzig geworden." to "Es sind 320 geworden.",
            "einhundert" to "100",
            "zweihundert" to "200",
            "hundertzwanzig" to "120",
            "einhunderteins" to "101",
            "neunhundertneunundneunzig" to "999",
            "zweitausend" to "2000",
            "eintausend" to "1000",
            "zweitausendfünf" to "2005",
            "zweitausendfünfundzwanzig" to "2025",
            "zwölftausend" to "12000",
            "hunderttausend" to "100000",
            "dreihunderttausend" to "300000",
            "zweihundertdreitausend" to "203000",
            "dreihundertzwölftausendvierhundertfünfundfünfzig" to "312455",
            "neunhundertneunundneunzigtausendneunhundertneunundneunzig" to "999999",
            "tausendeinhundert" to "1100",
            "einundzwanzigtausend" to "21000",
        )
    }

    @Test
    fun `years spoken in hundreds`() {
        check(
            "neunzehnhundertneunundachtzig" to "1989",
            "Im Jahr neunzehnhundert war das anders." to "Im Jahr 1900 war das anders.",
        )
    }

    @Test
    fun `swiss spelling of tens is understood`() {
        check(
            "dreissigtausend" to "30000",
            "dreißigtausend" to "30000",
            "zweihundertdreissig" to "230",
        )
    }

    @Test
    fun `capitalised and sentence start`() {
        check(
            "Zwölftausendfünfhundert Franken" to "12500 Franken",
            "Dreihundert Leute kamen." to "300 Leute kamen.",
            "ZWEIHUNDERT" to "200",
        )
    }

    @Test
    fun `magnitudes split by the recognizer`() {
        check(
            "zwölftausend fünfhundert Franken" to "12500 Franken",
            "zwölf tausend fünfhundert Franken" to "12500 Franken",
            "drei hundert zwanzig" to "320",
            "hundert zwanzig" to "120",
            "zwei tausend" to "2000",
            "zweitausend zwanzig" to "2020",
        )
    }

    @Test
    fun `split words are not merged`() {
        // Only a magnitude joins words; "fünf zehn" is not 15.
        check(
            "fünf zehn Leute" to "fünf zehn Leute",
            "zwei drei vier" to "zwei drei vier",
            "zwölftausend fünf Leute" to "12000 fünf Leute",
            "vierzig fünf" to "vierzig fünf",
        )
    }

    // Million and Milliarde

    @Test
    fun `exact multiples keep the word`() {
        check(
            "zwei Millionen" to "2 Millionen",
            "zwei Millionen Franken" to "2 Millionen Franken",
            "eine Million Euro" to "1 Million Euro",
            "mit einer Million Euro" to "mit 1 Million Euro",
            "zwanzig Millionen" to "20 Millionen",
            "zweihundert Millionen" to "200 Millionen",
            "hundert Millionen Dollar" to "100 Millionen Dollar",
            "eine Milliarde" to "1 Milliarde",
            "zwei Milliarden" to "2 Milliarden",
            "dreihundert Milliarden Euro" to "300 Milliarden Euro",
        )
    }

    @Test
    fun `millions with a remainder are written in full`() {
        check(
            "zwei Millionen dreihunderttausend" to "2300000",
            "zwei Millionen dreihunderttausend Euro" to "2300000 Euro",
            "zwölf Millionen fünfhunderttausend" to "12500000",
            "zwei Millionen zweihundert" to "2000200",
            "zwei Milliarden dreihundert Millionen" to "2300000000",
            "eine Million zweihunderttausend" to "1200000",
        )
    }

    @Test
    fun `millions are left alone without a multiplier`() {
        check(
            "Millionen Menschen" to "Millionen Menschen",
            "viele Millionen Euro" to "viele Millionen Euro",
            "ein paar Millionen" to "ein paar Millionen",
            "eine halbe Million" to "eine halbe Million",
            "Millionenschaden" to "Millionenschaden",
            "zwei Millionen vier Personen" to "2 Millionen vier Personen",
        )
    }

    @Test
    fun `plural must match the count`() {
        check(
            "zwei Million" to "zwei Million",
            "eine Millionen" to "eine Millionen",
        )
    }

    // Units and currencies

    @Test
    fun `small numbers before a unit`() {
        check(
            "zwanzig Euro" to "20 Euro",
            "Das kostet zwanzig Euro." to "Das kostet 20 Euro.",
            "fünf Prozent" to "5 Prozent",
            "zwölf Kilometer" to "12 Kilometer",
            "dreissig Franken" to "30 Franken",
            "zwei Kilo Mehl" to "2 Kilo Mehl",
            "achtzehn Grad" to "18 Grad",
            "zehn Megabyte" to "10 Megabyte",
            "fünfzig Cent" to "50 Cent",
            "null Prozent" to "0 Prozent",
            "einundzwanzig Meter" to "21 Meter",
            "zwanzig CHF" to "20 CHF",
            "zwanzig EUR" to "20 EUR",
            "fünf km" to "5 km",
            "hundert Prozent" to "100 Prozent",
            "tausend Euro" to "1000 Euro",
        )
    }

    @Test
    fun `article before a unit is one`() {
        check(
            "ein Kilometer" to "1 Kilometer",
            "Ein Euro" to "1 Euro",
            "eine Stunde" to "eine Stunde",
            "einen Euro" to "1 Euro",
            "ein Prozent" to "1 Prozent",
        )
    }

    @Test
    fun `currency code or sign before the number`() {
        check(
            "CHF zwanzig" to "CHF 20",
            "EUR fünfzig" to "EUR 50",
            "€ zwanzig" to "€ 20",
            "$ dreissig" to "$ 30",
            "Fr. zwanzig" to "Fr. 20",
        )
    }

    @Test
    fun `symbol after the number`() {
        check(
            "zwanzig %" to "20 %",
            "dreissig €" to "30 €",
        )
    }

    @Test
    fun `number after the unit belongs to it`() {
        // "zwei Euro fünfzig" is 2,50 Euro; half-converted it would read worse than as said.
        check(
            "zwei Euro fünfzig" to "zwei Euro fünfzig",
            "ein Meter achtzig" to "ein Meter achtzig",
            "drei Franken zwanzig" to "drei Franken zwanzig",
        )
    }

    @Test
    fun `units in compounds and hyphens stay`() {
        check(
            "zwanzig Kilometerstand" to "zwanzig Kilometerstand",
            "zwanzig Euro-Scheine" to "zwanzig Euro-Scheine",
            "ein Euro-Stück" to "ein Euro-Stück",
            "zwei Prozentpunkte" to "2 Prozentpunkte",
        )
    }

    // Ranges

    @Test
    fun `ranges are written alike`() {
        check(
            "zwanzig bis dreissig Euro" to "20 bis 30 Euro",
            "zwischen fünf und zehn Prozent" to "zwischen 5 und 10 Prozent",
            "von zwei bis drei Kilometer" to "von 2 bis 3 Kilometer",
            "fünf bis zehn bis fünfzehn Prozent" to "5 bis 10 bis 15 Prozent",
            "ein bis zwei Kilometer" to "1 bis 2 Kilometer",
            "zwanzig bis dreihundert Leute" to "20 bis 300 Leute",
        )
    }

    @Test
    fun `ranges without a unit stay`() {
        check(
            "zwei bis drei Personen" to "zwei bis drei Personen",
            "zwischen fünf und zehn Leuten" to "zwischen fünf und zehn Leuten",
            "fünf und zehn Euro" to "fünf und 10 Euro",
        )
    }

    // Decimals

    @Test
    fun `decimals with a unit`() {
        check(
            "drei Komma fünf Prozent" to "3,5 Prozent",
            "Das sind drei Komma fünf Prozent mehr." to "Das sind 3,5 Prozent mehr.",
            "null Komma fünf Prozent" to "0,5 Prozent",
            "zwei Komma null fünf Prozent" to "2,05 Prozent",
            "zwölf Komma fünf Kilometer" to "12,5 Kilometer",
            "eins Komma fünf Liter" to "1,5 Liter",
            "zwei Komma fünf Millionen Euro" to "2,5 Millionen Euro",
            "drei Komma eins vier Milliarden" to "3,14 Milliarden",
            "hundertzwanzig Komma fünf Euro" to "120,5 Euro",
            "drei bis vier Komma fünf Prozent" to "3 bis 4,5 Prozent",
        )
    }

    /// Parakeet writes the spoken "Komma" as a punctuation comma ("Drei, fünf Prozent.").
    @Test
    fun `the models comma is the decimal comma`() {
        check(
            "Drei, fünf Prozent." to "3,5 Prozent.",
            "drei, fünf Prozent" to "3,5 Prozent",
            "Das sind drei, fünf Prozent mehr." to "Das sind 3,5 Prozent mehr.",
            "Null, fünf Prozent." to "0,5 Prozent.",
            "Zwölf, fünf Kilometer" to "12,5 Kilometer",
            "Hundertzwanzig, fünf Euro" to "120,5 Euro",
            "Drei, fünf %" to "3,5 %",
            "Zwei, fünf Liter Wasser" to "2,5 Liter Wasser",
            "Eins, fünf Prozent" to "1,5 Prozent",
            // "Komma" kept as a word, with commas around it.
            "Drei, Komma, fünf Prozent." to "3,5 Prozent.",
            "Drei Komma, fünf Prozent." to "3,5 Prozent.",
            "Drei, Komma fünf Prozent." to "3,5 Prozent.",
            "Drei Komma fünf Prozent." to "3,5 Prozent.",
            "Zwei, Komma fünf Millionen Euro" to "2,5 Millionen Euro",
            "Zwei, Komma null fünf Prozent" to "2,05 Prozent",
            // Digits the recognizer wrote without the decimal comma.
            "3, 5 Prozent" to "3,5 Prozent",
            "3 Komma 5 Prozent" to "3,5 Prozent",
            "Das sind 12, 5 Kilometer." to "Das sind 12,5 Kilometer.",
            "3,5 Prozent" to "3,5 Prozent",
        )
    }

    @Test
    fun `lists and plain commas stay`() {
        check(
            "drei, fünf, sieben Äpfel" to "drei, fünf, sieben Äpfel",
            "Drei, fünf Äpfel" to "Drei, fünf Äpfel",
            "drei, fünf Personen" to "drei, fünf Personen",
            "zwei, drei, vier Prozent" to "zwei, drei, 4 Prozent",
            "3, 5, 7 Prozent" to "3, 5, 7 Prozent",
            "3, 5 Äpfel" to "3, 5 Äpfel",
            "Ich habe drei, fünf Minuten Zeit." to "Ich habe drei, fünf Minuten Zeit.",
            // Only a single digit after the comma; "fünfzig" could be 0,5 or 0,50.
            "drei, fünfzig Euro" to "drei, 50 Euro",
            "Eins, zwei, drei Euro" to "Eins, zwei, 3 Euro",
            // The article is not a number here.
            "ein, fünf Prozent" to "ein, 5 Prozent",
            // The number after the unit belongs to it.
            "drei, fünf Euro fünfzig" to "drei, fünf Euro fünfzig",
        )
    }

    @Test
    fun `decimals without a unit stay`() {
        check(
            "drei Komma fünf" to "drei Komma fünf",
            "Version drei Komma fünf ist da." to "Version drei Komma fünf ist da.",
            "drei Komma fünf Wasser" to "drei Komma fünf Wasser",
        )
    }

    @Test
    fun `unreadable decimals stay as said`() {
        check(
            // A fraction spoken as one number is ambiguous (0,5 or 0,50), so nothing changes.
            "drei Komma fünfzig Euro" to "drei Komma fünfzig Euro",
            "dreihundert Komma fünfhundert Euro" to "dreihundert Komma fünfhundert Euro",
            "dreihundert Komma" to "dreihundert Komma",
            "Hallo Komma wie geht es dir" to "Hallo Komma wie geht es dir",
        )
    }

    // Staying as words

    @Test
    fun `small standalone numbers stay`() {
        check(
            "zwei Personen" to "zwei Personen",
            "Wir sind zu dritt, nicht zu viert." to "Wir sind zu dritt, nicht zu viert.",
            "eins" to "eins",
            "einer" to "einer",
            "ein Haus" to "ein Haus",
            "eine Frau" to "eine Frau",
            "zehn Minuten" to "zehn Minuten",
            "vierundzwanzig Stunden" to "vierundzwanzig Stunden",
            "zwölf Uhr" to "zwölf Uhr",
            "fünf Uhr dreißig" to "fünf Uhr dreißig",
            "neunundneunzig" to "neunundneunzig",
            "Die drei Fragezeichen" to "Die drei Fragezeichen",
            "null Ahnung" to "null Ahnung",
            "Ich habe zwanzig Mails bekommen." to "Ich habe zwanzig Mails bekommen.",
        )
    }

    @Test
    fun `ordinals and idioms stay`() {
        check(
            "auf einen Blick" to "auf einen Blick",
            "zweimal" to "zweimal",
            "dreimal so viel" to "dreimal so viel",
            "das zweite Mal" to "das zweite Mal",
            "der zwanzigste Mai" to "der zwanzigste Mai",
            "zweihundertste" to "zweihundertste",
            "tausendste" to "tausendste",
            "zweitausendster Besucher" to "zweitausendster Besucher",
            "Ein Drittel der Leute" to "Ein Drittel der Leute",
            "Einer von zehn" to "Einer von zehn",
            "Das ist die Nummer eins." to "Das ist die Nummer eins.",
            "Hunderte Menschen" to "Hunderte Menschen",
            "Tausende Euro" to "Tausende Euro",
            "hundertprozentig sicher" to "hundertprozentig sicher",
            "tausendfach" to "tausendfach",
            "hundertmal" to "hundertmal",
            "Dreitausender" to "Dreitausender",
            "tausendundeine Nacht" to "tausendundeine Nacht",
            "hunderteinhalb" to "hunderteinhalb",
        )
    }

    @Test
    fun `bare hundert and tausend need a unit`() {
        check(
            "tausend Dank" to "tausend Dank",
            "Tausend Dank für alles" to "Tausend Dank für alles",
            "hundert Gründe" to "hundert Gründe",
            "Hundert" to "Hundert",
        )
    }

    @Test
    fun `numbers glued to other characters stay`() {
        check(
            "Zwanzig-Euro-Schein" to "Zwanzig-Euro-Schein",
            "dreihundert-Franken-Note" to "dreihundert-Franken-Note",
            "tausend@firma.de" to "tausend@firma.de",
            "www.zweitausend.de" to "www.zweitausend.de",
            "tausend/zwanzig" to "tausend/zwanzig",
            "zweihundert2" to "zweihundert2",
        )
    }

    @Test
    fun `digits are left alone`() {
        check(
            "20 Euro" to "20 Euro",
            "12500 Franken" to "12500 Franken",
            "12.500 Franken" to "12.500 Franken",
            "3,5 Prozent" to "3,5 Prozent",
            "2 Millionen" to "2 Millionen",
        )
    }

    // Several numbers in one text

    @Test
    fun `several numbers in one text`() {
        assertEquals(
            "Das Budget ist 2 Millionen Franken, davon 20 Prozent für Marketing und 300 Euro für Kaffee.",
            format("Das Budget ist zwei Millionen Franken, davon zwanzig Prozent für Marketing und dreihundert Euro für Kaffee."),
        )
        assertEquals(
            "Wir haben zwei Personen, aber 12000 Euro und zehn Minuten.",
            format("Wir haben zwei Personen, aber zwölftausend Euro und zehn Minuten."),
        )
    }

    @Test
    fun `multiple lines`() {
        assertEquals(
            "Erstens 20 Euro.\nZweitens 300 Franken.",
            format("Erstens zwanzig Euro.\nZweitens dreihundert Franken."),
        )
    }

    @Test
    fun `text without numbers is untouched`() {
        val text = "Wir treffen uns morgen im Büro.\n\nDanach gehen wir essen."
        assertEquals(text, format(text))
        assertEquals("", format(""))
        assertEquals("   ", format("   "))
    }

    @Test
    fun `decomposed umlauts are read`() {
        // "fünf" as "u" plus a combining diaeresis, as some recognizers write it.
        assertEquals("5 Prozent", format("fu\u0308nf Prozent"))
    }

    // Language

    @Test
    fun `only german`() {
        assertEquals("zwölftausendfünfhundert Franken", format("zwölftausendfünfhundert Franken", "en"))
        assertEquals("twelve thousand five hundred francs", format("twelve thousand five hundred francs", "en"))
        assertEquals("twenty euros", format("twenty euros", "en"))
        assertEquals("zwanzig Euro", format("zwanzig Euro", "en-US"))
        assertEquals("20 Euro", format("zwanzig Euro", "de-CH"))
        assertEquals("20 Euro", format("zwanzig Euro", "DE"))
    }

    @Test
    fun `english words are never numbers`() {
        check(
            "one hundred" to "one hundred",
            "a thousand times" to "a thousand times",
            "five percent" to "five percent",
        )
    }

    // Whole pipeline
    //
    // These run SpokenNumbers inside TranscriptPostProcessor, which is not part of this port
    // (it is ported separately). The Swift bodies are kept as comments so they can be enabled
    // once TranscriptPostProcessor exists in Kotlin.
    //
    // private func processor(swiss: Bool = false, language: String = "de") -> TranscriptPostProcessor {
    //     TranscriptPostProcessor(language: language, swissSpelling: swiss)
    // }


    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline standard german`() {
        // assertEquals(
        //     processor().process("Das kostet zwölftausendfünfhundert Franken."),
        //     "Das kostet 12500 Franken."
        // )
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline swiss groups the converted number`() {
        // let p = processor(swiss: true)
        // assertEquals(p.process("Das kostet zwölftausendfünfhundert Franken."), "Das kostet 12’500 Franken.")
        // assertEquals(p.process("zwölftausendfünfhundert Franken"), "12’500 Franken")
        // assertEquals(p.process("Wir zahlen CHF zwölftausendfünfhundert."), "Wir zahlen CHF 12’500.")
        // assertEquals(p.process("Das sind zwei Millionen dreihunderttausend Euro."), "Das sind 2’300’000 Euro.")
        // assertEquals(p.process("Das sind zwei Millionen Franken."), "Das sind 2 Millionen Franken.")
        // assertEquals(p.process("Das sind zwanzig Franken."), "Das sind 20 Franken.")
        // assertEquals(p.process("Es sind drei Komma fünf Prozent."), "Es sind 3,5 Prozent.")
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline model comma as decimal comma`() {
        // assertEquals(processor().process("Drei, fünf Prozent."), "3,5 Prozent.")
        // let swiss = processor(swiss: true)
        // // Percent keeps the comma, an amount with two decimals gets the Swiss point.
        // assertEquals(swiss.process("Drei, fünf Prozent."), "3,5 Prozent.")
        // assertEquals(swiss.process("Zwei Komma fünf null Franken."), "2.50 Franken.")
        // assertEquals(swiss.process("Zwei, fünf Franken."), "2,5 Franken.")
        // assertEquals(processor().process("Zwei Komma fünf null Franken."), "2,50 Franken.")
        // assertEquals(processor().process("Wir kaufen drei, fünf, sieben Äpfel."), "Wir kaufen drei, fünf, sieben Äpfel.")
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline keeps small numbers as words`() {
        // assertEquals(processor().process("Wir sind zwei Personen."), "Wir sind zwei Personen.")
        // assertEquals(processor(swiss: true).process("Wir sind zwei Personen."), "Wir sind zwei Personen.")
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline english is untouched`() {
        // assertEquals(
        //     processor(language: "en").process("It costs zwölftausendfünfhundert Franken."),
        //     "It costs zwölftausendfünfhundert Franken."
        // )
        // var automatic = processor()
        // automatic.language = TranscriptPostProcessor.automaticLanguage
        // assertEquals(
        //     automatic.process("It costs twelve thousand five hundred dollars, nothing more than that."),
        //     "It costs twelve thousand five hundred dollars, nothing more than that."
        // )
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline automatic language resolves german`() {
        // var automatic = processor()
        // automatic.language = TranscriptPostProcessor.automaticLanguage
        // assertEquals(
        //     automatic.process("Das Angebot liegt bei zwölftausendfünfhundert Franken, mehr geht nicht."),
        //     "Das Angebot liegt bei 12500 Franken, mehr geht nicht."
        // )
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline runs after fixed replacements`() {
        // var p = processor()
        // p.replacements = [TermReplacement(spoken: "zwanzig euro", written: "20 €")]
        // assertEquals(p.process("Das kostet zwanzig Euro."), "Das kostet 20 €.")
    }

    @Disabled("Needs TranscriptPostProcessor, which is not part of this port")
    @Test
    fun `pipeline times are still times`() {
        // assertEquals(
        //     processor().process("Der Slot ist von 16 Uhr 45 bis 17 Uhr 5 und kostet zwanzig Euro."),
        //     "Der Slot ist von 16:45 bis 17:05 Uhr und kostet 20 Euro."
        // )
    }
}

