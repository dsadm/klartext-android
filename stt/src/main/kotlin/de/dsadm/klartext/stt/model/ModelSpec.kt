package de.dsadm.klartext.stt.model

/** One file of a speech model, pinned to an exact revision and checksum. */
data class ModelFile(val name: String, val url: String, val sizeBytes: Long, val sha256: String)

/** A speech model as a set of files that must all be present and intact. */
data class ModelSpec(val id: String, val files: List<ModelFile>) {
    val totalBytes: Long get() = files.sumOf { it.sizeBytes }
}

/** Result of checking a model directory against its [ModelSpec]. */
sealed interface ModelCheck {
    data object Ready : ModelCheck
    data class Missing(val files: List<String>) : ModelCheck
    data class Corrupt(val files: List<String>) : ModelCheck
}
