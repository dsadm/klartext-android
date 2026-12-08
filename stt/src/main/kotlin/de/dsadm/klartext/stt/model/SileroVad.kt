package de.dsadm.klartext.stt.model

/**
 * Silero VAD (MIT), the voice activity detector used to split long recordings at pauses.
 * The sherpa-onnx release asset is a fixed file; size and SHA-256 pin it so it can never drift.
 */
object SileroVad {
    const val FILE_NAME = "silero_vad.onnx"

    val spec = ModelSpec(
        id = "silero-vad",
        files = listOf(
            ModelFile(
                name = FILE_NAME,
                url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
                sizeBytes = 643_854,
                sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
            ),
        ),
    )
}
