package de.dsadm.klartext.data

/** Notes an error the app caught and survived, for the crash report. Implemented by [CrashLog]. */
fun interface ErrorRecorder {
    fun record(error: Throwable)
}
