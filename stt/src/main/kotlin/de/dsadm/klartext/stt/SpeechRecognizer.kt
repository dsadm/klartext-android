package de.dsadm.klartext.stt

/** Wandelt 16-kHz-Mono-Audio lokal in Text um. Audio verlässt das Gerät nie. */
interface SpeechRecognizer {
    suspend fun transcribe(samples: FloatArray, sampleRate: Int = 16_000): String
}
