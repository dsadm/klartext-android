package de.dsadm.klartext.meeting

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.support.GermanVariant
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class SummariesTest {
    private class SummaryArchive : MeetingArchive {
        val summaries = mutableMapOf<String, MeetingSummary>()
        var saveFails = false
        override suspend fun list(recordingActive: Boolean) = emptyList<Meeting>()
        override suspend fun find(id: String): Meeting? = null
        override suspend fun transcript(id: String): MeetingTranscript? = null
        override suspend fun saveTranscript(id: String, transcript: MeetingTranscript) = error("not here")
        override suspend fun summary(id: String) = summaries[id]
        override suspend fun saveSummary(id: String, summary: MeetingSummary) {
            if (saveFails) throw IOException("disk full")
            summaries[id] = summary
        }
        override suspend fun deleteAudio(id: String) = error("not here")
        override suspend fun delete(id: String) = error("not here")
    }

    private val archive = SummaryArchive()
    private val errors = mutableListOf<Throwable>()
    private val openAi = ProviderConfig(ProviderKind.OPENAI)
    private val onDevice = ProviderConfig(ProviderKind.ON_DEVICE)
    private var settings = allowed(openAi)

    private fun allowed(config: ProviderConfig) =
        DictationSettings(provider = config, meetingConsent = DictationSettings.consentId(config), germanVariant = GermanVariant.STANDARD)

    /** What the provider was asked, in order: instruction to text. */
    private val asked = mutableListOf<Pair<String, String>>()
    private var answer: suspend (system: String, user: String) -> String = { _, _ -> "Zusammenfassung\nGut." }
    private val client = ChatClient { system, user ->
        asked += system to user
        answer(system, user)
    }

    private val summaries = Summaries(archive, { settings }, { client }, { errors += it }, now = { 1_000 })

    private val names = listOf("Sprecher 1", "Sprecher 2")
    private val transcript = MeetingTranscript(
        listOf(SpeakerTurn(0, "Wir nehmen das Angebot an."), SpeakerTurn(1, "Gut, ich schreibe der Firma.")),
        createdAt = 5,
        names = mapOf(0 to "Anna"),
    )
    private fun long(turns: Int) = MeetingTranscript(
        List(turns) { SpeakerTurn(it % 2, "Beitrag Nummer $it. " + "Wir reden hier über das Budget und die Planung. ".repeat(20)) },
        createdAt = 5,
    )

    private suspend fun run(transcript: MeetingTranscript = this.transcript) = summaries.summarize("m", transcript, names).toList()

    @Test
    fun `a short transcript is one request and the summary is saved with the names used`() = runTest {
        val steps = run()

        val summary = MeetingSummary("Zusammenfassung\nGut.", 1_000, mapOf(0 to "Anna"))
        assertEquals(listOf(SummaryStep.Writing(null), SummaryStep.Done(summary)), steps)
        assertEquals(summary, archive.summaries["m"])
        val (system, user) = asked.single()
        assertEquals("Anna: Wir nehmen das Angebot an.\n\nSprecher 2: Gut, ich schreibe der Firma.", user)
        assertTrue("„Sprecher 1“, „Sprecher 2“" in system)
    }

    @Test
    fun `without consent nothing leaves the device`() = runTest {
        settings = settings.copy(meetingConsent = null)
        assertEquals(listOf(SummaryStep.Failed(SummaryFailure.NeedsConsent(openAi))), run())
        settings = allowed(openAi).copy(provider = ProviderConfig(ProviderKind.MISTRAL))
        assertEquals(listOf(SummaryStep.Failed(SummaryFailure.NeedsConsent(ProviderConfig(ProviderKind.MISTRAL)))), run())
        assertEquals(0, asked.size)
    }

    @Test
    fun `another address needs new consent, another model does not`() {
        val own = ProviderConfig(ProviderKind.OPENAI_COMPATIBLE, baseUrl = "http://localhost:1/v1")
        assertTrue(allowed(own).allowsMeetings(own.copy(model = "anderes")))
        assertFalse(allowed(own).allowsMeetings(own.copy(baseUrl = "https://example.org/v1")))
    }

    @Test
    fun `on the device no consent is needed and the wait is named`() = runTest {
        settings = DictationSettings(provider = onDevice, germanVariant = GermanVariant.STANDARD)
        val steps = run(long(10))
        assertTrue(steps.last() is SummaryStep.Done)
        val waits = steps.filterIsInstance<SummaryStep.Working>().map { it.minutes!! }
        assertTrue(waits.first() > waits.last(), "$waits")
        assertTrue(waits.last() >= 1)
        assertTrue(asked.all { it.second.length <= 5_000 })
    }

    @Test
    fun `without a provider it says so`() = runTest {
        settings = DictationSettings()
        assertEquals(listOf(SummaryStep.Failed(SummaryFailure.NoProvider)), run())
    }

    @Test
    fun `a long transcript is read in parts, then the notes are combined`() = runTest {
        answer = { system, user -> if ("Ausschnitt" in system) "- Notiz ${user.substringAfter("Nummer ").substringBefore(".")}" else "Zusammenfassung\nAlles." }
        val steps = run(long(150))

        val parts = asked.size - 1
        assertEquals((1..parts).map { SummaryStep.Reading(it, parts, null) } + SummaryStep.Writing(null), steps.dropLast(1))
        assertTrue(parts >= 2)
        assertTrue(asked.all { it.second.length <= 60_000 })
        (0 until 150).forEach { turn -> assertEquals(1, asked.dropLast(1).count { "Nummer $turn." in it.second }) }
        assertTrue("- Notiz 0\n\n- Notiz " in asked.last().second)
        assertEquals("Zusammenfassung\nAlles.", archive.summaries["m"]?.text)
    }

    @Test
    fun `notes that don't get shorter end in too long, never in a cut`() = runTest {
        answer = { _, user -> user }
        assertEquals(SummaryStep.Failed(SummaryFailure.TooLong), run(long(150)).last())
        assertNull(archive.summaries["m"])
    }

    @Test
    fun `deadlines are checked against the whole transcript, not the notes`() = runTest {
        answer = { system, _ ->
            if ("Ausschnitt" in system) "- Anna holt das Angebot bis Freitag"
            else "To-dos\n- Anna: Angebot holen (bis Freitag)\n- Ben: Budget prüfen (bis Montag)"
        }
        val said = long(150).let { it.copy(turns = it.turns + SpeakerTurn(0, "Ich hole das Angebot bis Freitag.")) }
        run(said)
        assertEquals("To-dos\n- Anna: Angebot holen (bis Freitag)\n- Ben: Budget prüfen", archive.summaries["m"]?.text)
    }

    @Test
    fun `Swiss spelling applies to German meetings only`() = runTest {
        settings = settings.copy(germanVariant = GermanVariant.SWISS)
        answer = { _, _ -> "Zusammenfassung\nDie Straße ist groß." }
        run()
        assertEquals("Zusammenfassung\nDie Strasse ist gross.", archive.summaries["m"]?.text)
        assertTrue("Schweizer Rechtschreibung" in asked.last().first)

        answer = { _, _ -> "Summary\nThe team meets at Hauptstraße." }
        run(MeetingTranscript(listOf(SpeakerTurn(0, "We have to send the offer to the company and then we will see what they think.")), 5))
        assertEquals("Summary\nThe team meets at Hauptstraße.", archive.summaries["m"]?.text)
        assertTrue(asked.last().first.startsWith("You receive"))
        assertFalse("Schweizer" in asked.last().first)
    }

    @Test
    fun `a failure names its reason and keeps the earlier summary`() = runTest {
        val before = MeetingSummary("Alt", 1)
        archive.summaries["m"] = before
        answer = { _, _ -> throw ProviderException(ProviderError.Network) }
        assertEquals(SummaryStep.Failed(SummaryFailure.Provider(ProviderError.Network)), run().last())
        answer = { _, _ -> "Es tut mir leid, ich kann dabei nicht helfen." }
        assertEquals(SummaryStep.Failed(SummaryFailure.Provider(ProviderError.BadResponse)), run().last())
        assertEquals(emptyList<Throwable>(), errors)
        answer = { _, _ -> "Neu" }
        archive.saveFails = true
        assertEquals(SummaryStep.Failed(SummaryFailure.Unexpected), run().last())
        assertEquals(1, errors.size)
        assertEquals(before, archive.summaries["m"])
    }

    @Test
    fun `cancelling saves nothing`() = runTest {
        answer = { _, _ -> awaitCancellation() }
        val job = launch { run() }
        runCurrent()
        job.cancel()
        runCurrent()
        assertEquals(1, asked.size)
        assertNull(archive.summaries["m"])
        assertEquals(emptyList<Throwable>(), errors)
    }
}
