package de.dsadm.klartext.data

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

/**
 * Saving can fail through no fault of the code: storage full, or the Keystore refusing. That is
 * noted with [record] and told to the user (the app shows [events]), never a crash.
 */
class SaveFailures(private val record: (Throwable) -> Unit = {}) {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** One per failed save the user should hear about. */
    val events: SharedFlow<Unit> = _events.asSharedFlow()

    /** Runs [save]. False when it failed, after noting it. Any other exception is a bug and is thrown. */
    suspend fun attempt(save: suspend () -> Unit): Boolean = attemptQuietly(save).also { if (!it) _events.tryEmit(Unit) }

    /** Like [attempt] for work the user didn't ask for. */
    suspend fun attemptQuietly(save: suspend () -> Unit): Boolean = try {
        save()
        true
    } catch (e: IOException) {
        failed(e)
    } catch (e: GeneralSecurityException) {
        failed(e)
    } catch (e: ProviderException) {
        // What the Android Keystore throws when it can't make a key; not a GeneralSecurityException.
        failed(e)
    }

    private fun failed(error: Exception): Boolean {
        record(error)
        return false
    }
}
