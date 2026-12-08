package de.dsadm.klartext.stt

import de.dsadm.klartext.stt.model.ModelStore

/**
 * Hands out one shared recognizer once the model is ready; keeps it loaded between dictations.
 * [get] reads preferences and file sizes, so call it off the main thread.
 */
class RecognizerProvider(private val store: ModelStore) {
    private var recognizer: SherpaRecognizer? = null

    fun get(): SherpaRecognizer? {
        // Checked outside the lock so a slow disk never holds up another caller.
        val dir = store.directory?.takeIf { store.isReady }
        synchronized(this) {
            if (dir == null) {
                releaseLocked()
                return null
            }
            return recognizer ?: SherpaRecognizer(dir).also { recognizer = it }
        }
    }

    /** A transcription still running keeps its native model until it is done; see [SherpaRecognizer.close]. */
    @Synchronized
    fun release() = releaseLocked()

    private fun releaseLocked() {
        recognizer?.close()
        recognizer = null
    }
}
