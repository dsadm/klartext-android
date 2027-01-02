package de.dsadm.klartext.stt

/** Records 16 kHz mono audio for one Diktat. [AudioRecorder] is the real one. */
interface Microphone {
    fun hasPermission(): Boolean

    /**
     * Starts recording. Returns false when the microphone is not available. [onLimit] is called,
     * on any thread, when the recording reached its longest duration: nothing more is recorded,
     * and [stop] returns what there is.
     */
    suspend fun start(onLimit: () -> Unit): Boolean

    /** Stops and returns everything recorded since [start]; empty when nothing was recording. */
    suspend fun stop(): FloatArray

    /** Stops without waiting; the recording is dropped. */
    fun cancel()
}
