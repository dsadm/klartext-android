package de.dsadm.klartext.stt

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A native object that one caller at a time may use, created on first use. [close] never frees it
 * while a caller is still inside [use]: in that case the running caller frees it when it is done.
 * Freeing it under a running decode would crash the process (use-after-free).
 */
class ExclusiveResource<T : Any>(
    private val create: () -> T,
    private val free: (T) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val mutex = Mutex()
    private var value: T? = null // only touched while holding [mutex]
    @Volatile private var closed = false

    /** Runs [block] with the object, creating it if needed. Throws [ClosedException] after [close]. */
    suspend fun <R> use(block: (T) -> R): R {
        try {
            return mutex.withLock {
                if (closed) throw ClosedException()
                withContext(dispatcher) { block(value ?: create().also { value = it }) }
            }
        } finally {
            // close() came in while we held the lock and left the freeing to us.
            if (closed) freeIfIdle()
        }
    }

    /** Frees the object now, or as soon as the caller currently inside [use] is done. */
    fun close() {
        closed = true
        freeIfIdle()
    }

    private fun freeIfIdle() {
        if (!mutex.tryLock()) return // the holder checks [closed] after unlocking and frees it then
        try {
            value?.let(free)
            value = null
        } finally {
            mutex.unlock()
        }
    }

    class ClosedException : IllegalStateException("resource already closed")
}
