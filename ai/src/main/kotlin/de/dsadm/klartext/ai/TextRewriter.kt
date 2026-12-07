package de.dsadm.klartext.ai

import de.dsadm.klartext.core.Mode

/** Schreibt ein Transkript im gewählten Modus über den eigenen Anbieter um. */
interface TextRewriter {
    suspend fun rewrite(transcript: String, mode: Mode): String
}
