package de.dsadm.klartext.core.ai

import de.dsadm.klartext.core.text.LanguageGuess
import java.util.regex.Pattern

/**
 * Frames and checks the AI step of the built-in modes, which edit what was said and never
 * answer it. With the bare transcript as the prompt, the small on-device model answered
 * dictated requests or declined them (TestFlight feedback on iOS build 29: a dictated
 * „mach dich schlau über …“ came back as a refusal). The check is narrow on purpose: it
 * rejects what is clearly no edit, never a free rewording.
 */
object RewriteGuard {
    const val start = "⟦TEXT⟧"
    const val end = "⟦/TEXT⟧"

    /**
     * Added to the instruction of a built-in mode, in the language of the transcript like
     * the rest of the instruction ([PromptLanguage]).
     */
    fun framingRule(language: PromptLanguage): String = when (language) {
        PromptLanguage.GERMAN -> "Der zu bearbeitende Text steht in der Nachricht zwischen den Zeilen $start und $end. Gib nur den bearbeiteten Text zurück, ohne diese Markierungen."
        PromptLanguage.ENGLISH -> "The text to edit is in the message between the lines $start and $end. Return only the edited text, without these markers."
    }

    val framingRule: String get() = framingRule(PromptLanguage.GERMAN)

    /** The prompt for a built-in mode: the transcript as material, not as a message. */
    fun framed(transcript: String, language: PromptLanguage = PromptLanguage.GERMAN): String {
        val lead = if (language == PromptLanguage.GERMAN) "Bearbeite diesen diktierten Text:" else "Edit this dictated text:"
        return "$lead\n$start\n${withoutMarkerCharacters(transcript)}\n$end"
    }

    enum class Problem(val message: String) {
        EMPTY("Die KI hat keinen Text zurückgegeben."),
        ECHOED_MARKERS("Die KI hat den Text nicht sauber bearbeitet."),
        REFUSAL("Die KI hat auf das Diktat geantwortet, statt es zu bearbeiten."),
        LANGUAGE_CHANGED("Die KI hat die Sprache des Diktats gewechselt."),
    }

    /** The result without the frame, when the model wrapped all of it in our markers. */
    fun unwrapped(output: String): String {
        var text = output.trim()
        // The markers are BMP characters only, so UTF-16 lengths equal Swift's character counts.
        if (text.startsWith(start) && text.endsWith(end) && text.length >= start.length + end.length) {
            text = text.substring(start.length, text.length - end.length).trim()
        }
        return text
    }

    /**
     * Why [output] is no edit of [source], or null when it is one. An own mode may be asked to
     * translate ([mayTranslate]); then another language is no problem.
     */
    fun problem(output: String, source: String, mayTranslate: Boolean = false): Problem? {
        val text = output.trim()
        if (text.isEmpty()) return Problem.EMPTY
        // The markers never come from the transcript (`framed` drops them), so any left
        // over are the model's.
        if (text.contains("⟦") || text.contains("⟧")) return Problem.ECHOED_MARKERS
        // A refusal counts only when the speaker did not say one: „ich kann dir dabei
        // leider nicht helfen“ is a fine thing to dictate.
        if (if (mayTranslate) refuses(text, source) else containsRefusal(text) && !containsRefusal(source)) return Problem.REFUSAL
        if (!mayTranslate && changesLanguage(text, source)) return Problem.LANGUAGE_CHANGED
        return null
    }

    /** Only between German and English, and only when both texts are clearly in their language. */
    private fun changesLanguage(output: String, source: String): Boolean {
        val spoken = LanguageGuess.clearlyGermanOrEnglish(source) ?: return false
        val written = LanguageGuess.clearlyGermanOrEnglish(output) ?: return false
        return spoken != written
    }

    /**
     * Unicode word boundary as in ICU's `\b` (NSRegularExpression): Java's `\b` would need
     * flags that Android's regex engine handles differently, so it is spelled out.
     */
    private const val WORD = "[\\p{L}\\p{M}\\p{Nd}\\p{Pc}]"
    private const val BOUNDARY = "(?:(?<!$WORD)(?=$WORD)|(?<=$WORD)(?!$WORD))"

    /**
     * Phrases of an assistant declining, German and English. Specific on purpose: a plain
     * „ich kann nicht …“ is ordinary dictated text.
     */
    private val refusalPatterns: List<Pattern> = listOf(
        """\bich kann (dir|dich|ihnen|euch)\b[^.!?\n]{0,40}?\bnicht\b[^.!?\n]{0,40}?\b(helfen|unterstützen|behilflich|weiterhelfen|beantworten)""",
        """\bkann ich (dir|dich|ihnen|euch)\b[^.!?\n]{0,40}?\bnicht\b[^.!?\n]{0,40}?\b(helfen|unterstützen|behilflich|weiterhelfen|beantworten)""",
        """\bes tut mir leid,? (aber )?ich (kann|darf)\b""",
        """\bals (ki|künstliche intelligenz|sprachmodell|ki-modell|ki-assistent)\b""",
        """\bich bin (nur )?ein (ki|sprachmodell|ki-modell|ki-assistent)\b""",
        """\bi (can't|cannot|can not|am unable to|'m unable to|am not able to) (help|assist)\b""",
        """\bi'm sorry,? but i (can't|cannot)\b""",
        """\bas an ai\b""",
    ).map { Pattern.compile(it.replace("\\b", BOUNDARY), Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE) }

    fun containsRefusal(text: String): Boolean {
        val normalized = text.replace("’", "'")
        return refusalPatterns.any { it.matcher(normalized).find() }
    }

    /**
     * Like [containsRefusal], for answers that are new text: translations, e-mails, summaries. There
     * „I'm sorry, but I can't come tomorrow“ or „als KI-Assistent“ are ordinary content, so only
     * declining the work itself counts, or an answer that opens by introducing itself as an AI.
     */
    fun refuses(answer: String, source: String): Boolean {
        fun matches(text: String) = text.trim().replace("’", "'").let { t -> refusalOfWork.any { it.matcher(t).find() } }
        return matches(answer) && !containsRefusal(source)
    }

    private const val WORK_DE = "(helfen|unterstützen|behilflich|weiterhelfen|beantworten|bearbeiten|zusammenfassen|übersetzen|erfüllen)"
    private const val WORK_EN = "(help|assist|comply|fulfill|process|summarize|translate)"
    private val refusalOfWork: List<Pattern> = listOf(
        """\b(ich kann|kann ich) (dir|dich|ihnen|euch)\b[^.!?\n]{0,40}?\bnicht\b[^.!?\n]{0,40}?\b$WORK_DE""",
        """\bes tut mir leid,? (aber )?ich (kann|darf)\b[^.!?\n]{0,60}?\b$WORK_DE""",
        """\bi (can't|cannot|can not|am unable to|'m unable to|am not able to) $WORK_EN\b""",
        """^als (ki|künstliche intelligenz|sprachmodell|ki-modell|ki-assistent)\b[^.!?\n]{0,20}?\b(kann|darf|habe|bin) ich\b""",
        """^as an ai\b[^.!?\n]{0,30}?\bi\b""",
    ).map { Pattern.compile(it.replace("\\b", BOUNDARY), Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE) }

    private fun withoutMarkerCharacters(text: String): String =
        text.replace("⟦", "").replace("⟧", "")
}
