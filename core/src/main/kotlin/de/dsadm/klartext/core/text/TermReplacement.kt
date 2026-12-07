package de.dsadm.klartext.core.text

import kotlinx.serialization.Serializable

/** A fixed rule: whenever [spoken] appears as whole words, write [written] instead. */
@Serializable
data class TermReplacement(val spoken: String, val written: String) {
    val id: String get() = spoken.lowercase()
}
