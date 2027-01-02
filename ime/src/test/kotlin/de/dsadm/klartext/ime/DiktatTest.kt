package de.dsadm.klartext.ime

import android.text.InputType
import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.TermReplacement
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.Dictionary
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.ime.ui.Hint
import de.dsadm.klartext.ime.ui.KeyboardState.Phase
import de.dsadm.klartext.stt.Microphone
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sin

class DiktatTest {
    /** One second of a clearly voiced 220 Hz tone at about -10 dBFS. */
    private val speech = FloatArray(16_000) { (0.3 * sin(2 * PI * 220 * it / 16_000)).toFloat() }
    private val silence = FloatArray(16_000)

    private val cloud = DictationSettings(provider = ProviderConfig(ProviderKind.OPENAI))
    private val onDevice = DictationSettings(provider = ProviderConfig(ProviderKind.ON_DEVICE))

    private val email = Mode.Custom("custom-1", "Als E-Mail", "Mach daraus eine E-Mail.")

    @Test
    fun `own modes come after the built-in ones and write with their instruction`() = runTest {
        val setup = Setup(this)
        var instruction = ""
        setup.settings = cloud.copy(customModes = listOf(email), historyEnabled = true)
        setup.client = ChatClient { system, _ -> instruction = system; "Hallo Anna, bis morgen." }
        val field = FakeField()
        setup.diktat.enter(field, restarting = false)
        assertEquals(Mode.builtIn + email, setup.diktat.state.value.modes)
        setup.diktat.select(email)
        setup.diktat.press(0)
        runCurrent()
        setup.diktat.release(1_000)
        runCurrent()
        assertTrue(instruction.startsWith("Mach daraus eine E-Mail."), instruction)
        assertEquals(listOf("Hallo Anna, bis morgen."), field.inserted)
        assertEquals(listOf("Hallo Anna, bis morgen." to email as Mode), setup.remembered)
    }

    @Test
    fun `without a provider an own mode inserts the verbatim text with the hint`() = runTest {
        val setup = Setup(this)
        setup.settings = DictationSettings(customModes = listOf(email), defaultMode = email)
        val field = FakeField()
        setup.diktat.enter(field, restarting = false)
        setup.diktat.press(0)
        runCurrent()
        setup.diktat.release(1_000)
        runCurrent()
        assertEquals(1, field.inserted.size)
        assertEquals(Hint(R.string.fallback_no_provider, AppTarget.PROVIDER), setup.diktat.state.value.hint)
    }

    @Test
    fun `an own mode deleted or changed meanwhile is not kept when the field restarts`() = runTest {
        val setup = Setup(this)
        setup.settings = cloud.copy(customModes = listOf(email))
        setup.diktat.enter(FakeField(), restarting = false)
        setup.diktat.select(email)
        val changed = email.copy(name = "E-Mail kurz")
        setup.settings = cloud.copy(customModes = listOf(changed))
        setup.diktat.enter(FakeField(), restarting = true)
        assertEquals(changed, setup.diktat.state.value.mode)
        setup.settings = cloud
        setup.diktat.enter(FakeField(), restarting = true)
        assertEquals(Mode.WOERTLICH, setup.diktat.state.value.mode)
        runCurrent()
    }

    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private class FakeMicrophone(var samples: FloatArray) : Microphone {
        var permission = true
        var opens = true

        /** When set, opening waits for it, like a slow audio server. */
        var opening: CompletableDeferred<Unit>? = null
        var started = 0
        var cancelled = 0
        override fun hasPermission() = permission
        var onLimit = {}
        override suspend fun start(onLimit: () -> Unit): Boolean {
            started++
            this.onLimit = onLimit
            opening?.await()
            return opens
        }
        override suspend fun stop() = samples
        override fun cancel() {
            cancelled++
        }
    }

    private class FakeRecognizer : SpeechRecognizer {
        var heard: () -> String = { "Hallo Welt" }

        /** When set, recognition waits for it: the Diktat stays in "writing". */
        var recognition: CompletableDeferred<Unit>? = null
        var asked = false
        var warmUps = 0
        var warmUpFails = false
        override suspend fun transcribe(samples: FloatArray): String {
            asked = true
            recognition?.await()
            return heard()
        }
        override suspend fun warmUp() {
            warmUps++
            if (warmUpFails) error("model file unreadable")
        }
    }

    /** The on-device model: rewrites into [rewrite] and notes the instructions it got ready for. */
    private class OnDeviceClient(private val rewrite: String = "Umgeschrieben.", private val slow: Boolean = false) : ChatClient {
        val prepared = mutableListOf<String>()
        var preparationCancelled = false
        override suspend fun complete(system: String, user: String) = rewrite
        override suspend fun prepare(system: String) {
            prepared += system
            if (!slow) return
            try {
                awaitCancellation()
            } finally {
                preparationCancelled = true
            }
        }
    }

    private val multiLine = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

    private class FakeField(
        override val app: String? = null,
        override val inputType: Int = InputType.TYPE_CLASS_TEXT,
        private val before: String? = "",
        private val after: String? = "",
        override val hasSelection: Boolean = false,
    ) : Field {
        val inserted = mutableListOf<String>()
        override fun textBefore(max: Int) = before?.takeLast(max)
        override fun textAfter(max: Int) = after?.take(max)
        override fun insert(text: String) {
            inserted += text
        }
    }

    private inner class Setup(scope: CoroutineScope) {
        val microphone = FakeMicrophone(speech)
        val recognizer = FakeRecognizer()
        var modelReady = true
        var meetingRunning = false
        var settings = DictationSettings()
        var client: ChatClient = ChatClient { _, _ -> error("the provider must not be asked") }
        var rememberFails = false
        val errors = mutableListOf<Throwable>()
        val remembered = mutableListOf<Pair<String, Mode>>()
        val kept = mutableListOf<String>()
        val recordings = mutableListOf<Pair<FloatArray, Mode>>()
        var keepingFails = false
        var recognizerGone = false

        val pending = Diktat.PendingHint()
        val diktat = keyboard(scope, scope)

        /** Another keyboard of the same process; Android ends the scope [keyboard] when it destroys it. */
        fun keyboard(keyboard: CoroutineScope, writing: CoroutineScope) = Diktat(
            scope = keyboard,
            writing = writing,
            microphone = microphone,
            modelReady = { modelReady },
            recognizer = { recognizer.takeIf { modelReady && !recognizerGone } },
            meetingRunning = { meetingRunning },
            settings = { settings },
            // Unconfined: the word list loads in place, so runCurrent() does not miss it.
            klartext = Klartext(settings = { settings }, chatClient = { client }, recordError = { throw it }, io = Dispatchers.Unconfined, cpu = Dispatchers.Unconfined),
            remember = { text, mode ->
                if (rememberFails) error("history store broken")
                remembered += text to mode
            },
            keepRecording = { samples, mode ->
                if (keepingFails) error("disk full")
                recordings += samples to mode
            },
            recordError = { errors += it },
            keep = { kept += it },
            pending = pending,
            cpu = Dispatchers.Unconfined,
        )

        val phase get() = diktat.state.value.phase
        val hint get() = diktat.state.value.hint
        val mode get() = diktat.state.value.mode

        /** Holds the mic button for a second: a hold, not a tap. */
        fun TestScope.dictate(from: Long = 0) {
            diktat.press(from)
            runCurrent()
            diktat.release(from + 1_000)
            runCurrent()
        }

        fun <F : Field> TestScope.open(field: F, restarting: Boolean = false): F {
            diktat.enter(field, restarting)
            runCurrent()
            return field
        }
    }

    private fun diktat(test: suspend Setup.(TestScope) -> Unit) = runTest {
        Setup(backgroundScope).test(this)
    }

    // region Happy path

    @Test
    fun `holding, speaking and releasing inserts the text`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(listOf("Hallo Welt"), field.inserted)
        assertEquals(Phase.IDLE, phase)
        assertEquals(null, hint)
    }

    @Test
    fun `the text is remembered only with the history on`() = diktat { t ->
        t.open(FakeField())
        t.dictate()
        assertEquals(emptyList<Pair<String, Mode>>(), remembered)

        settings = DictationSettings(historyEnabled = true)
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt" to Mode.WOERTLICH), remembered)
    }

    @Test
    fun `the text is fitted to the words around the cursor`() = diktat { t ->
        recognizer.heard = { "Und dann los." }
        val field = FakeField(before = "Wir starten")
        t.open(field)
        t.dictate()
        assertEquals(listOf(" und dann los."), field.inserted)
    }

    @Test
    fun `at the end of a multi-line field with text a space follows, but not in the history`() = diktat { t ->
        settings = DictationSettings(historyEnabled = true)
        recognizer.heard = { "Bis morgen." }
        val field = FakeField(inputType = multiLine, before = "Ich komme. ")
        t.open(field)
        t.dictate()
        assertEquals(listOf("Bis morgen. "), field.inserted)
        assertEquals(listOf("Bis morgen." to Mode.WOERTLICH), remembered)
    }

    @Test
    fun `no space follows unless the field surely ends here`() = diktat { t ->
        recognizer.heard = { "Bis morgen." }
        val fields = mapOf(
            "empty field" to FakeField(inputType = multiLine),
            "text after the cursor" to FakeField(inputType = multiLine, before = "Hallo. ", after = "\nAnna"),
            "selection" to FakeField(inputType = multiLine, before = "Hallo. ", hasSelection = true),
            "text before unreadable" to FakeField(inputType = multiLine, before = null),
            "text after unreadable" to FakeField(inputType = multiLine, before = "Hallo. ", after = null),
            "single-line field" to FakeField(before = "Hallo. "),
        )
        var time = 0L
        for ((name, field) in fields) {
            t.open(field)
            t.dictate(from = time)
            time += 5_000
            assertEquals(listOf("Bis morgen."), field.inserted, name)
        }
    }

    @Test
    fun `a short tap keeps listening until the next press`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        diktat.press(0)
        t.runCurrent()
        diktat.release(100)
        t.runCurrent()
        assertEquals(Phase.LISTENING, phase)
        assertEquals(emptyList<String>(), field.inserted)

        diktat.press(4_000)
        t.runCurrent()
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    // endregion

    // region Longest duration

    @Test
    fun `at the longest duration the text is written and the user hears why`() = diktat { t ->
        val field = t.open(FakeField())
        diktat.press(0)
        t.runCurrent()
        microphone.onLimit()
        t.runCurrent()
        assertEquals(listOf("Hallo Welt"), field.inserted)
        assertEquals(Hint(R.string.time_limit), hint)
        // Letting go afterwards changes nothing, and the next press starts anew.
        diktat.release(301_000)
        t.dictate(from = 302_000)
        assertEquals(listOf("Hallo Welt", "Hallo Welt"), field.inserted)
        assertEquals(null, hint)
    }

    @Test
    fun `a limit reported late does not end the next recording`() = diktat { t ->
        t.open(FakeField())
        t.dictate()
        val late = microphone.onLimit
        diktat.press(5_000)
        t.runCurrent()
        late()
        t.runCurrent()
        assertEquals(Phase.LISTENING, phase)
    }

    // endregion

    // region Blocked starts

    @Test
    fun `a password field is never dictated into`() = diktat { t ->
        val field = FakeField(inputType = password)
        t.open(field)
        t.dictate()
        assertFalse(diktat.state.value.dictationAllowed)
        assertEquals(Hint(R.string.password_field), hint)
        assertEquals(0, microphone.started)
        assertEquals(emptyList<String>(), field.inserted)
    }

    @Test
    fun `without the microphone permission the hint leads to the setup, and the next press works once granted`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        microphone.permission = false
        t.dictate()
        assertEquals(Hint(R.string.need_microphone, AppTarget.SETUP), hint)
        assertEquals(0, microphone.started)

        microphone.permission = true
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    @Test
    fun `a running meeting keeps the microphone busy`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        meetingRunning = true
        t.dictate()
        assertEquals(Hint(R.string.mic_unavailable), hint)
        assertEquals(0, microphone.started)

        meetingRunning = false
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    @Test
    fun `a missing speech model leads to the setup, and the next press works once it is there`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        modelReady = false
        t.dictate()
        assertEquals(Hint(R.string.need_model, AppTarget.SETUP), hint)
        assertEquals(Phase.IDLE, phase)
        assertEquals(emptyList<String>(), field.inserted)

        modelReady = true
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    @Test
    fun `a microphone that does not open says it is busy, and the next press tries again`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        microphone.opens = false
        t.dictate()
        assertEquals(Hint(R.string.mic_unavailable), hint)
        assertEquals(emptyList<String>(), field.inserted)

        microphone.opens = true
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    // endregion

    // region Opening the microphone takes a moment

    @Test
    fun `a release before the microphone is open waits for it and then writes`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        microphone.opening = CompletableDeferred()
        t.dictate()
        assertEquals(Phase.WORKING, phase)

        microphone.opening!!.complete(Unit)
        t.runCurrent()
        assertEquals(listOf("Hallo Welt"), field.inserted)
        assertEquals(Phase.IDLE, phase)
    }

    @Test
    fun `a microphone that fails to open after the release shows why and writes nothing`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        microphone.opening = CompletableDeferred()
        microphone.opens = false
        t.dictate()

        microphone.opening!!.complete(Unit)
        t.runCurrent()
        assertEquals(Hint(R.string.mic_unavailable), hint)
        assertEquals(Phase.IDLE, phase)
        assertEquals(emptyList<String>(), field.inserted)
        assertFalse(recognizer.asked)
    }

    @Test
    fun `a press while the last text is still being written is ignored`() = diktat { t ->
        val field = FakeField()
        t.open(field)
        recognizer.recognition = CompletableDeferred()
        t.dictate()
        t.dictate(from = 2_000)
        assertEquals(Phase.WORKING, phase)
        assertEquals(1, microphone.started)

        recognizer.recognition!!.complete(Unit)
        t.runCurrent()
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt", "Hallo Welt"), field.inserted)
    }

    // endregion

    // region Changing fields

    @Test
    fun `changing fields while listening closes the microphone and writes nothing`() = diktat { t ->
        val first = FakeField(app = "chat.one")
        t.open(first)
        diktat.press(0)
        t.runCurrent()

        val second = t.open(FakeField(app = "chat.two"))
        diktat.release(1_000)
        t.runCurrent()
        assertEquals(Phase.IDLE, phase)
        assertEquals(1, microphone.cancelled)
        assertEquals(emptyList<String>(), first.inserted)
        assertEquals(emptyList<String>(), second.inserted)
    }

    @Test
    fun `a text finished after the field changed does not land in the new field`() = diktat { t ->
        settings = DictationSettings(historyEnabled = true)
        recognizer.recognition = CompletableDeferred()
        val first = FakeField(app = "chat.one")
        t.open(first)
        t.dictate()
        assertEquals(Phase.WORKING, phase)

        val second = t.open(FakeField(app = "chat.two"))
        recognizer.recognition!!.complete(Unit)
        t.runCurrent()

        assertEquals(emptyList<String>(), first.inserted)
        assertEquals(emptyList<String>(), second.inserted)
        assertEquals(listOf("Hallo Welt" to Mode.WOERTLICH), remembered)
        // Not lost: it waits on the clipboard, and the new field says so.
        assertEquals(listOf("Hallo Welt"), kept)
        assertEquals(Hint(R.string.text_on_clipboard), hint)
        assertEquals(Phase.IDLE, phase)
    }

    @Test
    fun `a text finished after the keyboard closed is kept and the hint waits for the next field`() = diktat { t ->
        recognizer.recognition = CompletableDeferred()
        val field = FakeField()
        t.open(field)
        t.dictate()

        diktat.leave()
        recognizer.recognition!!.complete(Unit)
        t.runCurrent()
        assertEquals(emptyList<String>(), field.inserted)
        assertEquals(listOf("Hallo Welt"), kept)
        assertEquals(Phase.IDLE, phase)

        t.open(FakeField())
        assertEquals(Hint(R.string.text_on_clipboard), hint)
        t.open(FakeField())
        assertEquals(null, hint)
    }

    @Test
    fun `a text finished after the user switched keyboards is kept, and the next keyboard says so`() = diktat { t ->
        recognizer.recognition = CompletableDeferred()
        val alive = CoroutineScope(t.backgroundScope.coroutineContext + Job(t.backgroundScope.coroutineContext[Job]))
        val first = keyboard(alive, t.backgroundScope)
        first.enter(FakeField(), restarting = false)
        first.press(0)
        t.runCurrent()
        first.release(1_000)
        t.runCurrent()

        first.leave()
        alive.cancel()
        recognizer.recognition!!.complete(Unit)
        t.runCurrent()
        assertEquals(listOf("Hallo Welt"), kept)

        val next = keyboard(t.backgroundScope, t.backgroundScope)
        next.enter(FakeField(), restarting = false)
        assertEquals(Hint(R.string.text_on_clipboard), next.state.value.hint)
    }

    @Test
    fun `a recording goes on when its field restarts`() = diktat { t ->
        t.open(FakeField(app = "chat.one"))
        diktat.press(0)
        t.runCurrent()

        val restarted = t.open(FakeField(app = "chat.one"), restarting = true)
        assertEquals(Phase.LISTENING, phase)
        assertEquals(0, microphone.cancelled)
        diktat.release(1_000)
        t.runCurrent()
        assertEquals(listOf("Hallo Welt"), restarted.inserted)
    }

    @Test
    fun `a field that turns into a password field ends the recording`() = diktat { t ->
        t.open(FakeField(app = "chat.one"))
        diktat.press(0)
        t.runCurrent()
        t.open(FakeField(app = "chat.one", inputType = password), restarting = true)
        assertEquals(Phase.IDLE, phase)
        assertEquals(1, microphone.cancelled)
    }

    @Test
    fun `a field that restarts while writing still gets its text`() = diktat { t ->
        recognizer.recognition = CompletableDeferred()
        t.open(FakeField(app = "chat.one"))
        t.dictate()

        val restarted = t.open(FakeField(app = "chat.one"), restarting = true)
        recognizer.recognition!!.complete(Unit)
        t.runCurrent()

        assertEquals(listOf("Hallo Welt"), restarted.inserted)
        assertEquals(emptyList<String>(), kept)
        assertEquals(null, hint)
    }

    // endregion

    // region Modus

    @Test
    fun `each app opens in its own Modus, others in the default`() = diktat { t ->
        settings = DictationSettings(defaultMode = Mode.SAUBER, appModes = mapOf("chat.one" to Mode.LOCKER))
        t.open(FakeField(app = "chat.one"))
        assertEquals(Mode.LOCKER, mode)
        t.open(FakeField(app = "mail.app"))
        assertEquals(Mode.SAUBER, mode)
    }

    @Test
    fun `a tapped Modus stays when the field restarts, not in a new field`() = diktat { t ->
        t.open(FakeField(app = "chat.one"))
        diktat.select(Mode.GELASSEN)
        t.open(FakeField(app = "chat.one"), restarting = true)
        assertEquals(Mode.GELASSEN, mode)
        t.open(FakeField(app = "chat.one"))
        assertEquals(Mode.WOERTLICH, mode)
    }

    @Test
    fun `a Modus tapped while listening is the one written in and prepared for`() = diktat { t ->
        settings = onDevice
        val model = OnDeviceClient(slow = true)
        client = model
        val field = t.open(FakeField())
        diktat.select(Mode.GELASSEN)
        diktat.press(0)
        t.runCurrent()
        diktat.select(Mode.SAUBER)
        t.runCurrent()

        assertTrue(model.preparationCancelled)
        assertEquals(2, model.prepared.size)
        assertNotEquals(model.prepared[0], model.prepared[1])

        diktat.release(1_000)
        t.runCurrent()
        assertEquals(listOf("Umgeschrieben."), field.inserted)
    }

    @Test
    fun `a tap during a slow Schreibschritt inserts the verbatim text at once`() = diktat { t ->
        settings = onDevice.copy(historyEnabled = true)
        client = object : ChatClient {
            override suspend fun complete(system: String, user: String): String = awaitCancellation()
        }
        val field = t.open(FakeField())
        diktat.select(Mode.SAUBER)
        t.dictate()
        assertEquals(Phase.WORKING, phase)
        assertTrue(diktat.state.value.skippable)

        diktat.press(5_000)
        diktat.release(5_050)
        t.runCurrent()

        assertEquals(listOf("Hallo Welt"), field.inserted)
        assertEquals(listOf("Hallo Welt" to Mode.WOERTLICH), remembered)
        assertEquals(Phase.IDLE, phase)
        assertEquals(null, hint)
        assertFalse(diktat.state.value.skippable)
    }

    @Test
    fun `a tap while still recognising is ignored`() = diktat { t ->
        recognizer.recognition = CompletableDeferred()
        val field = t.open(FakeField())
        t.dictate()
        assertFalse(diktat.state.value.skippable)
        diktat.press(5_000)
        diktat.release(5_050)
        t.runCurrent()
        assertEquals(Phase.WORKING, phase)

        recognizer.recognition!!.complete(Unit)
        t.runCurrent()
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    @Test
    fun `the on-device model gets ready while the user speaks`() = diktat { t ->
        settings = onDevice
        val model = OnDeviceClient()
        client = model
        t.open(FakeField())
        diktat.select(Mode.SAUBER)
        diktat.press(0)
        t.runCurrent()
        assertEquals(1, model.prepared.size)
    }

    @Test
    fun `closing the keyboard stops getting the on-device model ready`() = diktat { t ->
        settings = onDevice
        val model = OnDeviceClient(slow = true)
        client = model
        t.open(FakeField())
        diktat.select(Mode.SAUBER)
        diktat.press(0)
        t.runCurrent()

        diktat.leave()
        t.runCurrent()
        assertTrue(model.preparationCancelled)
        assertEquals(Phase.IDLE, phase)
    }

    // endregion

    // region What was heard

    @Test
    fun `nothing recognised inserts nothing and says so`() = diktat { t ->
        recognizer.heard = { "   " }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(Hint(R.string.nothing_heard), hint)
        assertEquals(emptyList<String>(), field.inserted)
    }

    @Test
    fun `a short silent recording never reaches the recogniser`() = diktat { t ->
        microphone.samples = silence
        recognizer.heard = { "Untertitel im Auftrag des ZDF, 2021" }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(Hint(R.string.nothing_heard), hint)
        assertFalse(recognizer.asked)
        assertEquals(emptyList<String>(), field.inserted)
    }

    @Test
    fun `a credit over speech is not inserted, but the recording is kept`() = diktat { t ->
        recognizer.heard = { "Untertitel im Auftrag des ZDF, 2021" }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(Hint(R.string.recognition_failed_kept, AppTarget.DICTATIONS), hint)
        assertEquals(listOf(speech to Mode.WOERTLICH), recordings)
        assertEquals(emptyList<String>(), field.inserted)
    }

    @Test
    fun `a credit on hardly any speech is dropped`() = diktat { t ->
        recognizer.heard = { "Untertitel im Auftrag des ZDF, 2021" }
        microphone.samples = FloatArray(16_000) { if (it < 3_200) speech[it] else 0f }
        val field = t.open(FakeField())
        t.dictate()
        assertEquals(Hint(R.string.nothing_heard), hint)
        assertEquals(0, recordings.size)
        assertEquals(emptyList<String>(), field.inserted)
    }

    @Test
    fun `a recogniser failure is reported, not thrown, and the recording is kept with its mode`() = diktat { t ->
        recognizer.heard = { error("onnx crashed") }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(Hint(R.string.recognition_failed_kept, AppTarget.DICTATIONS), hint)
        assertEquals(listOf(speech to Mode.WOERTLICH), recordings)
        assertEquals(Phase.IDLE, phase)
        assertEquals(emptyList<String>(), field.inserted)
    }

    @Test
    fun `a model that went missing while speaking keeps the recording`() = diktat { t ->
        t.open(FakeField())
        recognizerGone = true
        t.dictate()
        assertEquals(Hint(R.string.need_model_kept, AppTarget.DICTATIONS), hint)
        assertEquals(1, recordings.size)
    }

    @Test
    fun `settings read after the first field opened still bring its modes, but never undo a tap`() = diktat { t ->
        t.open(FakeField())
        settings = cloud.copy(customModes = listOf(email), defaultMode = email)
        diktat.settingsChanged()
        assertEquals(email, mode)
        assertEquals(Mode.builtIn + email, diktat.state.value.modes)
        diktat.select(Mode.SAUBER)
        diktat.settingsChanged()
        assertEquals(Mode.SAUBER, mode)
    }

    @Test
    fun `silence and a dropped Diktat are never kept`() = diktat { t ->
        recognizer.heard = { error("onnx crashed") }
        microphone.samples = silence
        t.open(FakeField())
        t.dictate()
        assertEquals(Hint(R.string.nothing_heard), hint)
        recognizerGone = true
        t.dictate(from = 5_000)
        assertEquals(Hint(R.string.need_model, AppTarget.SETUP), hint)

        microphone.samples = speech
        diktat.press(10_000)
        t.runCurrent()
        diktat.leave()
        t.runCurrent()
        assertEquals(0, recordings.size)
    }

    @Test
    fun `when the recording can't be kept, the hint promises nothing and the keyboard goes on`() = diktat { t ->
        keepingFails = true
        recognizer.heard = { error("onnx crashed") }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(Hint(R.string.recognition_failed), hint)
        recognizer.heard = { "Hallo Welt" }
        t.dictate(from = 5_000)
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    @Test
    fun `a recording kept after the keyboard closed is said in the next field`() = diktat { t ->
        recognizer.recognition = CompletableDeferred()
        recognizer.heard = { error("onnx crashed") }
        t.open(FakeField())
        t.dictate()
        diktat.leave()
        recognizer.recognition!!.complete(Unit)
        t.runCurrent()
        t.open(FakeField())
        assertEquals(Hint(R.string.recognition_failed_kept, AppTarget.DICTATIONS), hint)
    }

    @Test
    fun `spoken times are written as digits`() = diktat { t ->
        recognizer.heard = { "Wir treffen uns um 9 Uhr 30 im Büro." }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(listOf("Wir treffen uns um 9:30 Uhr im Büro."), field.inserted)
    }

    @Test
    fun `the user's dictionary is applied`() = diktat { t ->
        settings = DictationSettings(
            dictionary = Dictionary(
                terms = listOf("HubSpot"),
                replacements = listOf(TermReplacement(spoken = "mfg", written = "Mit freundlichen Grüßen")),
            ),
        )
        recognizer.heard = { "Die Kontakte liegen in Hub Spot, mfg" }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(listOf("Die Kontakte liegen in HubSpot, Mit freundlichen Grüßen"), field.inserted)
    }

    // endregion

    // region Schreibschritt

    @Test
    fun `Sauber inserts the Schreibschritt of the Anbieter`() = diktat { t ->
        settings = cloud
        client = ChatClient { _, _ -> "Ich komme morgen um 9 Uhr ins Büro." }
        recognizer.heard = { "also ich komme ähm morgen um 9 Uhr ins Büro" }
        val field = FakeField()
        t.open(field)
        diktat.select(Mode.SAUBER)
        t.dictate()
        assertEquals(listOf("Ich komme morgen um 9 Uhr ins Büro."), field.inserted)
        assertEquals(null, hint)
    }

    @Test
    fun `a failing Anbieter leaves the verbatim text as Rueckfall and says why`() = diktat { t ->
        settings = cloud
        client = ChatClient { _, _ -> throw ProviderException(ProviderError.RateLimited) }
        recognizer.heard = { "Ich komme morgen." }
        val field = FakeField()
        t.open(field)
        diktat.select(Mode.GELASSEN)
        t.dictate()
        assertEquals(listOf("Ich komme morgen."), field.inserted)
        assertEquals(Hint(R.string.fallback_rate_limited), hint)
        assertEquals(Phase.IDLE, phase)
    }

    @Test
    fun `a Rueckfall is remembered as Woertlich, because that is what was inserted`() = diktat { t ->
        settings = cloud.copy(historyEnabled = true)
        client = ChatClient { _, _ -> throw ProviderException(ProviderError.RateLimited) }
        recognizer.heard = { "Ich komme morgen." }
        t.open(FakeField())
        diktat.select(Mode.GELASSEN)
        t.dictate()
        assertEquals(listOf("Ich komme morgen." to Mode.WOERTLICH), remembered)
    }

    @Test
    fun `without an Anbieter the AI modes insert the verbatim text and lead to its settings`() = diktat { t ->
        recognizer.heard = { "Ich komme morgen." }
        val field = FakeField()
        t.open(field)
        diktat.select(Mode.LOCKER)
        t.dictate()
        assertEquals(listOf("Ich komme morgen."), field.inserted)
        assertEquals(Hint(R.string.fallback_no_provider, AppTarget.PROVIDER), hint)
    }

    @Test
    fun `Woertlich never calls the Anbieter`() = diktat { t ->
        settings = cloud
        var called = false
        client = ChatClient { _, _ -> called = true; "anders" }
        recognizer.heard = { "Ich komme morgen." }
        val field = FakeField()
        t.open(field)
        t.dictate()
        assertEquals(listOf("Ich komme morgen."), field.inserted)
        assertFalse(called)
    }

    // endregion

    // region Errors

    @Test
    fun `a history that can't be written is noted, but the inserted text counts as done`() = diktat { t ->
        settings = DictationSettings(historyEnabled = true)
        rememberFails = true
        val field = t.open(FakeField())
        t.dictate()
        assertEquals(listOf("Hallo Welt"), field.inserted)
        assertEquals(null, hint)
        assertEquals(Phase.IDLE, phase)
        assertEquals(listOf("history store broken"), errors.map { it.message })
    }

    @Test
    fun `the speech model warms up when the keyboard opens in a field it may dictate into`() = diktat { t ->
        t.open(FakeField())
        assertEquals(1, recognizer.warmUps)
        t.open(FakeField(inputType = password))
        assertEquals(1, recognizer.warmUps)
    }

    @Test
    fun `a failed warm-up is only noted`() = diktat { t ->
        recognizer.warmUpFails = true
        val field = FakeField()
        t.open(field)
        assertEquals(listOf("model file unreadable"), errors.map { it.message })
        assertEquals(null, hint)

        recognizer.warmUpFails = false
        t.dictate()
        assertEquals(listOf("Hallo Welt"), field.inserted)
    }

    // endregion
}
