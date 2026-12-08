package de.dsadm.klartext.llm

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnDemandTest {
    private val events = mutableListOf<String>()
    private var opened = 0

    private fun kotlinx.coroutines.test.TestScope.onDemand() = OnDemand(
        scope = backgroundScope,
        idleMillis = 120_000,
        open = { opened++; events += "open $opened"; "model $opened" },
        close = { events += "close $it" },
    )

    @Test
    fun `the model loads on first use and stays for the next one`() = runTest {
        val model = onDemand()

        assertEquals("model 1", model.use { it })
        assertEquals("model 1", model.use { it })

        assertEquals(listOf("open 1"), events)
    }

    @Test
    fun `the model is freed after two idle minutes and loads again when needed`() = runTest {
        val model = onDemand()
        model.use { }

        advanceTimeBy(120_001)
        runCurrent()
        assertEquals(listOf("open 1", "close model 1"), events)

        assertEquals("model 2", model.use { it })
    }

    @Test
    fun `each use starts the idle time again`() = runTest {
        val model = onDemand()
        model.use { }
        advanceTimeBy(100_000)
        model.use { }
        advanceTimeBy(100_000)
        runCurrent()

        assertEquals(listOf("open 1"), events)
    }

    @Test
    fun `a long answer is not freed while it is being written`() = runTest {
        val model = onDemand()

        model.use { delay(300_000) }
        runCurrent()

        assertEquals(listOf("open 1"), events)
    }

    @Test
    fun `release frees the model at once`() = runTest {
        val model = onDemand()
        model.use { }

        model.release()

        assertEquals(listOf("open 1", "close model 1"), events)
    }
}
