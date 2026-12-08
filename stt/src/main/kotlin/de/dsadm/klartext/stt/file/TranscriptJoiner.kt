package de.dsadm.klartext.stt.file

/** Joins the texts of consecutive audio chunks into one transcript. */
object TranscriptJoiner {
    private val whitespace = Regex("\\s+")
    private val attaching = Regex("^[.,;:!?…)\\]]")

    /**
     * Single spaces between pieces, empty pieces dropped, and no space before a piece that starts
     * with punctuation (the recognizer sometimes puts a comma or full stop at the start of a chunk).
     */
    fun join(pieces: List<String>): String {
        val out = StringBuilder()
        for (piece in pieces) {
            val text = piece.trim().replace(whitespace, " ")
            if (text.isEmpty()) continue
            if (out.isNotEmpty() && !attaching.containsMatchIn(text)) out.append(' ')
            out.append(text)
        }
        return out.toString()
    }
}
