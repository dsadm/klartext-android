package de.dsadm.klartext.stt

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ExclusiveResourceTest {
    private class Native {
        @Volatile var freed = false
    }

    private val created = mutableListOf<Native>()
    private val resource = ExclusiveResource(
        create = { Native().also { synchronized(created) { created += it } } },
        free = { it.freed = true },
        dispatcher = Dispatchers.IO,
    )

    @Test
    fun `creates the object once and reuses it`() = runBlocking {
        resource.use { }
        resource.use { }
        assertEquals(1, created.size)
    }

    @Test
    fun `close while idle frees at once`() = runBlocking {
        resource.use { }
        resource.close()
        assertTrue(created.single().freed)
    }

    @Test
    fun `close during use waits until the user is done`() = runBlocking {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val freedDuringUse = CompletableDeferred<Boolean>()
        val user = async(Dispatchers.IO) {
            resource.use { native ->
                inside.countDown()
                release.await(5, TimeUnit.SECONDS)
                freedDuringUse.complete(native.freed)
            }
        }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        resource.close() // the model was deleted while a transcription runs
        release.countDown()
        user.await()
        assertEquals(false, freedDuringUse.await())
        assertTrue(created.single().freed)
    }

    @Test
    fun `use after close fails and creates nothing`() = runBlocking {
        resource.close()
        assertThrows<ExclusiveResource.ClosedException> { runBlocking { resource.use { } } }
        assertEquals(0, created.size)
    }

    @Test
    fun `a waiting user after close gets an error and the object is still freed`() = runBlocking {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = async(Dispatchers.IO) {
            resource.use {
                inside.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        val second = async(Dispatchers.IO) { runCatching { resource.use { } } }
        resource.close()
        release.countDown()
        first.await()
        assertTrue(second.await().exceptionOrNull() is ExclusiveResource.ClosedException)
        assertTrue(created.single().freed)
    }
}
