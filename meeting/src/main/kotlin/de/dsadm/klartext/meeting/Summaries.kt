package de.dsadm.klartext.meeting

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.ai.InventedDeadlineFilter
import de.dsadm.klartext.core.ai.MeetingSummaryText
import de.dsadm.klartext.core.ai.MeetingSummaryText.Passage
import de.dsadm.klartext.core.ai.PromptLanguage
import de.dsadm.klartext.core.ai.RewriteGuard
import de.dsadm.klartext.core.support.SwissSpelling
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** Why there is no new summary. */
sealed interface SummaryFailure {
    data object NoProvider : SummaryFailure
    /** The transcript may go to [config] only once the user agreed. */
    data class NeedsConsent(val config: ProviderConfig) : SummaryFailure
    data class Provider(val error: ProviderError) : SummaryFailure
    /** Even the notes don't get short enough for one request. */
    data object TooLong : SummaryFailure
    /** Recorded; e.g. saving failed. */
    data object Unexpected : SummaryFailure
}

/** One step of writing a summary. */
sealed interface SummaryStep {
    /** A request is running; [minutes] is the wait still expected on the device, null elsewhere. */
    sealed interface Working : SummaryStep {
        val minutes: Int?
    }
    /** Part [part] of [parts] of a long transcript is being noted. */
    data class Reading(val part: Int, val parts: Int, override val minutes: Int?) : Working
    data class Writing(override val minutes: Int?) : Working
    data class Done(val summary: MeetingSummary) : SummaryStep
    data class Failed(val reason: SummaryFailure) : SummaryStep
}

/**
 * Writes the summary of an Abschrift with the user's Anbieter and saves it. Only the text of the
 * Abschrift with the names of the Sprecher goes out, and only with consent for this very Anbieter;
 * the check is made here, so no caller can forget it. Long ones are noted in parts first.
 *
 * @param chatClient The client for long requests. Moves off the caller's thread itself.
 */
class Summaries(
    private val archive: MeetingArchive,
    private val settings: suspend () -> DictationSettings,
    private val chatClient: suspend (ProviderConfig) -> ChatClient,
    private val recordError: (Throwable) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * Cancelling or a failure leaves an earlier summary as it is.
     *
     * @param speakers What unnamed Sprecher are called, by number; at least two, for the instruction.
     */
    fun summarize(id: String, transcript: MeetingTranscript, speakers: List<String>): Flow<SummaryStep> = flow {
        val settings = settings()
        val config = settings.provider
        when {
            config == null -> emit(SummaryStep.Failed(SummaryFailure.NoProvider))
            !settings.allowsMeetings(config) -> emit(SummaryStep.Failed(SummaryFailure.NeedsConsent(config)))
            else -> write(id, transcript, speakers, settings, config)
        }
    }.catch { e ->
        when (e) {
            is ProviderException -> emit(SummaryStep.Failed(SummaryFailure.Provider(e.error)))
            is CancellationException -> throw e
            is Exception -> {
                recordError(e)
                emit(SummaryStep.Failed(SummaryFailure.Unexpected))
            }
            else -> throw e
        }
    }

    private suspend fun FlowCollector<SummaryStep>.write(
        id: String,
        transcript: MeetingTranscript,
        speakers: List<String>,
        settings: DictationSettings,
        config: ProviderConfig,
    ) {
        val client = chatClient(config)
        fun name(speaker: Int) = transcript.nameOf(speaker) { speakers[it] }
        val whole = transcript.plainText { speakers[it] }
        // Without the names, which would count as words of their language.
        val language = PromptLanguage.of(transcript.turns.joinToString("\n") { it.text })
        val german = language == PromptLanguage.GERMAN
        val swiss = german && settings.germanVariant.isSwiss()
        // The Swiss rules take their room from the transcript.
        val limit = charactersPerRequest(config.kind) - (if (swiss) SwissSpelling.modelInstruction.length else 0)
        val wait = Wait(limit).takeIf { config.kind == ProviderKind.ON_DEVICE }

        var passages = transcript.turns.map { Passage(it.text, "${name(it.speaker)}: ") }
        var parts = MeetingSummaryText.parts(passages, limit)
        while (parts.size > 1) {
            val instruction = SwissSpelling.addingRules(MeetingSummaryText.partInstruction(language), swiss)
            val notes = parts.mapIndexed { i, part ->
                emit(SummaryStep.Reading(i + 1, parts.size, wait?.minutes(parts.drop(i).map { it.length }, notesSoFar = i)))
                ask(client, instruction, part)
            }
            // Notes about as long as what they are about would go round in circles.
            if (notes.sumOf { it.length } > parts.sumOf { it.length } * 3 / 4) {
                emit(SummaryStep.Failed(SummaryFailure.TooLong))
                return
            }
            passages = notes.map { Passage(it) }
            parts = MeetingSummaryText.parts(passages, limit)
        }

        val material = parts.single()
        emit(SummaryStep.Writing(wait?.minutes(listOf(material.length), notesSoFar = 0, last = true)))
        val instruction = MeetingSummaryText.finalInstruction(language, speakers[0], speakers[1])
        val answer = MeetingSummaryText.cleaned(ask(client, SwissSpelling.addingRules(instruction, swiss), material))
        // The instruction asks for the language of the meeting, so the words can be compared.
        val checked = InventedDeadlineFilter.filtered(answer, whole, sameLanguage = true)
        val text = (if (swiss) SwissSpelling.apply(checked) else checked).trim()
        if (text.isEmpty()) throw ProviderException(ProviderError.BadResponse)

        val summary = MeetingSummary(text, createdAt = now(), names = transcript.names)
        // Finished text is not thrown away by leaving the page in this moment.
        withContext(NonCancellable) { archive.saveSummary(id, summary) }
        emit(SummaryStep.Done(summary))
    }

    private suspend fun ask(client: ChatClient, instruction: String, text: String): String {
        val answer = client.completeFreely(instruction, text).trim()
        if (answer.isEmpty() || RewriteGuard.refuses(answer, text)) {
            throw ProviderException(ProviderError.BadResponse)
        }
        return answer
    }

    /**
     * How long the on-device model will still take, from the speeds measured on the target phone
     * (docs/labor/2026-12-08-gemma-3-4b-cache.md): 40 tokens a second read, 7.7 written. Notes and
     * summary are taken to be about 300 tokens. Rough, but the user knows whether to wait or not.
     */
    private class Wait(private val limit: Int) {
        /** [requests] are the lengths still to send in this round, the one starting now first. */
        fun minutes(requests: List<Int>, notesSoFar: Int, last: Boolean = false): Int {
            var seconds = requests.sumOf(::seconds)
            if (!last) {
                var material = (notesSoFar + requests.size) * NOTE_CHARACTERS
                while (material > limit) {
                    val parts = ceil(material.toDouble() / limit).toInt()
                    seconds += parts * seconds(limit)
                    // Two parts at least halve; the loop ends because a note is shorter than a part.
                    material = minOf(parts * NOTE_CHARACTERS, material - 1)
                }
                seconds += seconds(material)
            }
            return ceil(seconds / 60).toInt()
        }

        private fun seconds(characters: Int): Double =
            (characters + INSTRUCTION_CHARACTERS) / CHARACTERS_PER_TOKEN / 40 + NOTE_TOKENS / 7.7

        private companion object {
            const val CHARACTERS_PER_TOKEN = 3.5
            const val INSTRUCTION_CHARACTERS = 1_500
            const val NOTE_TOKENS = 300
            const val NOTE_CHARACTERS = 1_050
        }
    }

    private companion object {
        /** What fits one request, as in Blitztext; the on-device model has a context of 4096 tokens. */
        fun charactersPerRequest(kind: ProviderKind): Int = when (kind) {
            ProviderKind.ON_DEVICE -> 5_000
            // Ollama and others cut off what doesn't fit their often small context, without a word.
            ProviderKind.OPENAI_COMPATIBLE -> 6_000
            else -> 60_000
        }
    }
}
