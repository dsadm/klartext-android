package de.dsadm.klartext.stt

/** Turns 16 kHz mono audio into text, locally. Audio never leaves the device. */
fun interface SpeechRecognizer {
    suspend fun transcribe(samples: FloatArray): String

    /** Loads the model ahead of the first Diktat, so it is ready when the user stops speaking. */
    suspend fun warmUp() {}

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}
