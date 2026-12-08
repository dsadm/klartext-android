package de.dsadm.klartext.llm.labor

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.llm.Completion
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LaborTest {
    private fun completion(text: String) =
        Completion(text, promptTokens = 900, generatedTokens = 41, firstTokenMillis = 1500, totalMillis = 5500, stopReason = Completion.StopReason.END)

    @Test
    fun `the absatz sample is a paragraph of about 80 words`() {
        val words = LaborSamples.absatz.transcript.split(" ").size
        assertTrue(words in 70..95, "$words Wörter")
    }

    @Test
    fun `runner rewrites every sample in every mode with the production prompts`() = runTest {
        val systems = mutableListOf<String>()
        var pss = 0L
        val runner = LaborRunner(
            generator = { system, user, _ -> systems += system; completion(user.lines()[2].replaceFirstChar { it.uppercase() } + ".") },
            pssBytes = { pss += 1; pss },
        )

        val runs = runner.run().toList()

        assertEquals(9, runs.size)
        // Mode by mode, so the instruction is shared by consecutive runs and can be reused.
        assertEquals(List(3) { Mode.SAUBER } + List(3) { Mode.GELASSEN } + List(3) { Mode.LOCKER }, runs.map { it.mode })
        assertEquals(LaborSamples.all, runs.take(3).map { it.sample })
        assertTrue(systems[0].startsWith("Du bist ein Lektor und Schreibassistent."))
        assertTrue(systems[3].startsWith("Du erhältst ein emotional gesprochenes Transkript."))
        assertEquals("Ja hallo ich bin in zehn minuten da kannst du bitte schon mal die unterlagen ausdrucken danke.", runs[0].output)
        assertEquals((1L..9L).toList(), runs.map { it.pssBytes })
    }

    @Test
    fun `runner keeps the raw answer when the guards reject it`() = runTest {
        val runner = LaborRunner(generator = { _, _, _ -> completion("Es tut mir leid, aber ich kann das nicht umschreiben.") }, pssBytes = { 0 }, samples = listOf(LaborSamples.kurz))

        val run = runner.run().toList().first()

        assertNull(run.output)
        assertEquals("Es tut mir leid, aber ich kann das nicht umschreiben.", run.completion?.text)
    }

    @Test
    fun `report lists every run with numbers, output or the rejected raw answer`() {
        val ok = LaborRun(LaborSamples.kurz, Mode.SAUBER, "Ich bin gleich da.", completion("Ich bin gleich da."), 1_500L * 1024 * 1024)
        val rejected = LaborRun(LaborSamples.wutrede, Mode.GELASSEN, null, completion("Gerne!"), 1_600L * 1024 * 1024)
        val session = LaborSession("Gemma 3 1B", "libggml-cpu-android_armv9.2_2.so", 4, 4096, 2345, 1_200L * 1024 * 1024, listOf(ok, rejected))

        val report = LaborReport.format("Google Pixel 10 Pro XL · Android 17", listOf(session))

        assertEquals(
            """
            Klartext Labor · Google Pixel 10 Pro XL · Android 17

            == Gemma 3 1B ==
            Backend libggml-cpu-android_armv9.2_2.so · 4 Threads · Kontext 4096 · Laden 2.35 s · Speicher nach Laden 1200 MB

            [Kurz · Sauber]
            erstes Token 1.50 s · 10.0 Token/s · gesamt 5.50 s · Token 900 rein (0 wiederverwendet)/41 raus · Speicher 1500 MB
            Ich bin gleich da.

            [Wutrede · Gelassen]
            erstes Token 1.50 s · 10.0 Token/s · gesamt 5.50 s · Token 900 rein (0 wiederverwendet)/41 raus · Speicher 1600 MB
            Abgelehnt (END). Rohantwort:
            Gerne!

            """.trimIndent(),
            report,
        )
    }
}
