package de.dsadm.klartext.stt.model

/**
 * NVIDIA Parakeet TDT 0.6B v3, int8, as exported for sherpa-onnx (CC-BY-4.0).
 * Pinned to one Hugging Face revision so the checksums can never drift.
 */
object Parakeet {
    private const val REPO = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"
    private const val REVISION = "ed5d745623472f97cfc2e6c2916ee248798fc5a8"

    private fun file(name: String, size: Long, sha256: String) =
        ModelFile(name, "$REPO/resolve/$REVISION/$name", size, sha256)

    val spec = ModelSpec(
        id = "parakeet-tdt-0.6b-v3-int8",
        files = listOf(
            file("encoder.int8.onnx", 652_282_294, "1afbe69c1ffdabee94755f42e4daf1d93549131a3da11356bda84fcef0f2c479"),
            file("decoder.int8.onnx", 11_845_274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
            file("joiner.int8.onnx", 6_355_277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
            file("tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
        ),
    )
}
