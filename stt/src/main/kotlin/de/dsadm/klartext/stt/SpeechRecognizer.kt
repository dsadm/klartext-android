package de.dsadm.klartext.stt

/** Turns 16 kHz mono audio into text, locally. Audio never leaves the device. */
fun interface SpeechRecognizer {
    suspend fun transcribe(samples: FloatArray): String

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}
