package de.dsadm.klartext.llm

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Something expensive held only while it is used: opened on the first [use], closed once nobody
 * used it for [idleMillis]. A local model takes gigabytes, so the keyboard must not keep it.
 */
class OnDemand<T : Any>(
    private val scope: CoroutineScope,
    private val idleMillis: Long,
    private val open: suspend () -> T,
    private val close: suspend (T) -> Unit,
) {
    private val mutex = Mutex()
    private var value: T? = null
    private var idle: Job? = null

    /** Runs [block] with the opened value; uses run one after another. */
    suspend fun <R> use(block: suspend (T) -> R): R = mutex.withLock {
        idle?.cancel()
        val current = value ?: open().also { value = it }
        try {
            block(current)
        } finally {
            idle = scope.launch {
                delay(idleMillis)
                mutex.withLock { closeNow() }
            }
        }
    }

    /** Closes the value now, e.g. when the model is deleted. */
    suspend fun release() = mutex.withLock {
        idle?.cancel()
        closeNow()
    }

    private suspend fun closeNow() {
        val current = value ?: return
        value = null
        close(current)
    }
}
