package de.dsadm.klartext.core.text

/**
 * Small, dependency-free stand-in for Apple's `NLLanguageRecognizer`.
 *
 * Counts very frequent function words per language. That is crude, but the ported logic only
 * asks coarse questions ("is this English rather than German?", "is this clearly not German?")
 * and always falls back to German when the text says too little – like the original does.
 */
object LanguageGuess {
    enum class Language { GERMAN, ENGLISH, FRENCH, ITALIAN, SPANISH }

    private val stopwords: Map<Language, Set<String>> = mapOf(
        Language.GERMAN to setOf(
            "der", "die", "das", "und", "ist", "nicht", "ich", "du", "wir", "ihr", "sie", "es", "ein", "eine",
            "einen", "dem", "den", "des", "mit", "auf", "für", "von", "zu", "im", "in", "am", "bitte", "danke",
            "auch", "noch", "schon", "aber", "oder", "wenn", "dass", "kann", "können", "habe", "hast", "hat",
            "haben", "bin", "bist", "sind", "war", "wird", "werden", "mir", "mich", "dir", "dich", "uns",
            "euch", "mein", "meine", "dein", "deine", "heute", "morgen", "jetzt", "hier", "wie", "was",
            "wo", "warum", "nach", "bei", "über", "unter", "sehr", "gut", "mal", "ja", "nein", "doch",
            "um", "uhr", "gibt", "machen", "nur", "so", "als", "wieder", "sich", "man", "alle", "diese",
            "also", "will", "an", "zum", "zur", "aus", "bis", "fürs", "vom", "soll", "möchte", "muss",
        ),
        Language.ENGLISH to setOf(
            "the", "and", "is", "are", "was", "were", "not", "you", "we", "they", "he", "she", "it", "a",
            "an", "of", "to", "in", "on", "for", "with", "at", "by", "from", "this", "that", "these", "be",
            "have", "has", "had", "do", "does", "did", "can", "could", "will", "would", "should", "my",
            "your", "our", "their", "please", "thanks", "thank", "what", "where", "why", "how", "when",
            "today", "tomorrow", "now", "here", "there", "just", "also", "but", "or", "if", "so", "about",
            "me", "us", "them", "i", "i'm", "it's", "don't", "let's", "yes", "no", "very", "good", "all",
        ),
        Language.FRENCH to setOf(
            "le", "la", "les", "et", "est", "pas", "je", "tu", "nous", "vous", "ils", "elle", "un", "une",
            "des", "du", "de", "pour", "avec", "sur", "dans", "que", "qui", "ce", "cette", "mais", "ou",
            "merci", "bonjour", "oui", "non", "très", "bien", "aujourd'hui", "demain", "suis", "sont", "avez",
        ),
        Language.ITALIAN to setOf(
            "il", "lo", "gli", "le", "e", "è", "non", "io", "tu", "noi", "voi", "loro", "un", "una", "di",
            "per", "con", "su", "che", "questo", "questa", "ma", "grazie", "buongiorno", "sì", "molto",
            "bene", "oggi", "domani", "sono", "sei", "della", "delle", "del",
        ),
        Language.SPANISH to setOf(
            "el", "los", "las", "y", "es", "no", "yo", "tú", "nosotros", "ellos", "un", "una", "de", "para",
            "con", "en", "que", "este", "esta", "pero", "gracias", "hola", "sí", "muy", "bien", "hoy",
            "mañana", "soy", "son", "está", "del", "por",
        ),
    )

    /**
     * Share of recognised function words per language, summing to 1.0 – empty when none was found.
     * Words that belong to several languages count for each of them.
     */
    fun hypotheses(text: String): Map<Language, Double> {
        val words = words(text)
        val counts = Language.entries.associateWith { lang -> words.count { it in stopwords.getValue(lang) } }
        val total = counts.values.sum()
        if (total == 0) return emptyMap()
        return counts.filterValues { it > 0 }.mapValues { (_, count) -> count.toDouble() / total }
    }

    private val sharedCues = setOf("also", "will", "an")
    private val englishVerbs = setOf(
        "come", "help", "send", "work", "meet", "call", "attend", "order", "pay", "want", "wants",
        "need", "needs", "go", "join", "get", "take", "bring", "arrive", "leave", "start", "finish",
    )

    /** The most likely language, or `null` when the text has no recognisable function words. */
    fun dominant(text: String): Language? {
        val hypotheses = hypotheses(text)
        val best = hypotheses.maxByOrNull { it.value } ?: return null
        // Consult verbs only for the new German/English ties. A loanword like
        // "Call" on its own should not change the scores used for Swiss spelling.
        if (hypotheses[Language.GERMAN] == best.value && hypotheses[Language.ENGLISH] == best.value) {
            val tokens = words(text)
            if (tokens.any { it in sharedCues } && tokens.any { it in englishVerbs }) return Language.ENGLISH
        }
        if (hypotheses[Language.GERMAN] == best.value) return Language.GERMAN
        return best.key
    }

    private val onlyGerman = stopwords.getValue(Language.GERMAN) - stopwords.getValue(Language.ENGLISH)
    private val onlyEnglish = stopwords.getValue(Language.ENGLISH) - stopwords.getValue(Language.GERMAN)

    /** Fewer function words than this say too little. */
    private const val CLEAR_MINIMUM = 3

    /** How many times more often the clear language must appear than the other one. */
    private const val CLEAR_RATIO = 4

    /**
     * German or English when the text is beyond doubt in that language, otherwise `null`: for
     * short and mixed texts. Much stricter than [dominant], and words of both languages ("will",
     * "an", "also") do not count.
     */
    fun clearlyGermanOrEnglish(text: String): Language? {
        val words = words(text)
        val german = words.count { it in onlyGerman }
        val english = words.count { it in onlyEnglish }
        return when {
            german >= CLEAR_MINIMUM && german >= CLEAR_RATIO * english -> Language.GERMAN
            english >= CLEAR_MINIMUM && english >= CLEAR_RATIO * german -> Language.ENGLISH
            else -> null
        }
    }

    private fun words(text: String): List<String> =
        Regex("[\\p{L}']+").findAll(text.lowercase()).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()
}
