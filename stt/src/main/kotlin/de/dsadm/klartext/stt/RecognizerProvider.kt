package de.dsadm.klartext.stt

import de.dsadm.klartext.stt.model.ModelStore

/** Hands out one shared recognizer once the model is ready; keeps it loaded between dictations. */
class RecognizerProvider(private val store: ModelStore) {
    private var recognizer: SherpaRecognizer? = null

    @Synchronized
    fun get(): SherpaRecognizer? {
        if (!store.isReady) {
            release()
            return null
        }
        val dir = store.directory ?: return null
        return recognizer ?: SherpaRecognizer(dir).also { recognizer = it }
    }

    @Synchronized
    fun release() {
        recognizer?.close()
        recognizer = null
    }
}
