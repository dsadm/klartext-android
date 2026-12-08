package de.dsadm.klartext.llm.model

/** One GGUF language model file, pinned to an exact revision, size and checksum. */
data class LlmModel(
    val id: String,
    val name: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
)

/**
 * The Gemma 3 instruct models for the lab, Q4_K_M. Google's own repositories are gated behind a
 * login; these are ungated GGUF conversions of the same weights by the llama.cpp project (ggml-org).
 * Gemma is provided under the Gemma Terms of Use (https://ai.google.dev/gemma/terms).
 */
object LlmModels {
    private fun huggingFace(repo: String, revision: String, file: String) =
        "https://huggingface.co/$repo/resolve/$revision/$file"

    val gemma3_1b = LlmModel(
        id = "gemma-3-1b-it-q4_k_m",
        name = "Gemma 3 1B",
        fileName = "gemma-3-1b-it-Q4_K_M.gguf",
        url = huggingFace("ggml-org/gemma-3-1b-it-GGUF", "f9c28bcd85737ffc5aef028638d3341d49869c27", "gemma-3-1b-it-Q4_K_M.gguf"),
        sizeBytes = 806_058_240,
        sha256 = "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135",
    )

    val gemma3_4b = LlmModel(
        id = "gemma-3-4b-it-q4_k_m",
        name = "Gemma 3 4B",
        fileName = "gemma-3-4b-it-Q4_K_M.gguf",
        url = huggingFace("ggml-org/gemma-3-4b-it-GGUF", "d0976223747697cb51e056d85c532013931fe52e", "gemma-3-4b-it-Q4_K_M.gguf"),
        sizeBytes = 2_489_757_856,
        sha256 = "882e8d2db44dc554fb0ea5077cb7e4bc49e7342a1f0da57901c0802ea21a0863",
    )

    val all = listOf(gemma3_1b, gemma3_4b)
}
