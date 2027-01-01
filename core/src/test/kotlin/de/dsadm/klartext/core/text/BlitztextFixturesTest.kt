package de.dsadm.klartext.core.text

import de.dsadm.klartext.core.support.SwissSpelling
import de.dsadm.klartext.core.transcription.SpokenEmailAddress
import de.dsadm.klartext.core.transcription.SpokenNumbers
import de.dsadm.klartext.core.transcription.SpokenTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

/** Blitztext's own test cases for the ported rules; origin and commit in resources/blitztext/README.md. */
class BlitztextFixturesTest {
    @Serializable
    private data class Example(val input: String, val expected: String)

    @Serializable
    private data class Rule(val spoken: String, val written: String)

    @Serializable
    private data class Group(
        val rule: String,
        val group: String,
        val cases: List<Example>,
        val language: String = "de",
        val terms: List<String> = emptyList(),
        val dictionary: List<String> = emptyList(),
        val correctTerms: Boolean = true,
        val removeFillers: Boolean = true,
        val replacements: List<Rule> = emptyList(),
        val before: String? = null,
        val after: String? = null,
        val selection: String? = null,
        val swiss: Boolean = false,
    ) {
        fun apply(input: String): String {
            val processor = TranscriptPostProcessor(
                customTerms = terms,
                replacements = replacements.map { TermReplacement(it.spoken, it.written) },
                correctCustomTerms = correctTerms,
                removeFillerWords = removeFillers,
                language = language,
                isDictionaryWord = { it.lowercase() in dictionary },
                swissSpelling = swiss,
            )
            fun fit() = InsertionFitter.fit(input, before = before.orEmpty(), after = after.orEmpty())
            fun appendSpace(text: String) = InsertionFitter.appendingSpaceAtFieldEnd(
                text, before = before, after = before?.let { after.orEmpty() }, hasSelection = !selection.isNullOrEmpty(),
            )
            return when (rule) {
                "pipeline" -> processor.process(input)
                "numbers" -> SpokenNumbers.format(input, language = language)
                "time" -> SpokenTime.format(input, language = language)
                "email" -> SpokenEmailAddress.format(input)
                "swiss" -> SwissSpelling.apply(input)
                "terms" -> TranscriptPostProcessor.applyCustomTerms(input, terms, processor.correctionThreshold)
                "stutters" -> TranscriptPostProcessor.collapseStutters(input)
                "language" -> TranscriptPostProcessor.resolvedLanguage(language, input)
                "fit" -> fit()
                "appendSpace" -> appendSpace(input)
                "fitAndAppend" -> appendSpace(fit())
                else -> error("unknown rule $rule")
            }
        }
    }

    @TestFactory
    fun `Blitztext's cases give the same text`(): List<DynamicTest> = files.flatMap { file ->
        val json = javaClass.getResource("/blitztext/$file.json")!!.readText()
        Json.decodeFromString<List<Group>>(json).flatMap { group ->
            group.cases.map { example ->
                dynamicTest("$file ${group.group}: ${example.input}") {
                    val actual = group.apply(example.input)
                    if (example.input in deviations) {
                        assertNotEquals(example.expected, actual, "no longer differs: remove it from the deviations")
                    } else {
                        assertEquals(example.expected, actual)
                    }
                }
            }
        }
    }

    @Test
    fun `every deviation names an existing case`() {
        val all = files.joinToString("") { javaClass.getResource("/blitztext/$it.json")!!.readText() }
        for (input in deviations) assertTrue("\"$input\"" in all, input)
    }

    private companion object {
        /**
         * Inputs whose result differs on purpose, all for one reason: Blitztext asks Apple's
         * language recognizer, Klartext counts function words ([LanguageGuess]), so that no text
         * goes to another service and no further model is needed. Explained one by one in
         * resources/blitztext/README.md.
         */
        val deviations = setOf(
            "Budget update",
            "FYI",
            "Feedback",
            "Meeting",
            "Need assistance?",
            "Schedule quarterly planning.",
            "Der Sprint review is tomorrow.",
            "Find us at blackboat.com",
            "More info at blackboat.com",
            "Technical inquiries: contact support at example.com.",
            "Questions regarding shipments? Contact logistics at example.com.",
            "Need assistance? Contact support at example.com.",
            "Further questions? Contact support at example.com.",
            "Subscription renewals: email billing at example.com.",
            "Kindly remit CHF 12500,50 promptly.",
            "Veuillez régler CHF 12500,50 avant vendredi.",
        )

        val files = listOf(
            "InsertionFitter", "Language", "SpokenEmailAddress", "SpokenNumbers", "SpokenTime", "SwissSpelling",
            "TranscriptPostProcessor",
        )
    }
}
