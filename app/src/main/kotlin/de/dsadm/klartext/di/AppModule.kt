package de.dsadm.klartext.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import de.dsadm.klartext.ai.ProviderKeyStore
import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.data.CrashLog
import de.dsadm.klartext.data.ErrorRecorder
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.data.SaveFailures
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.stt.RecognizerProvider
import de.dsadm.klartext.stt.meeting.MeetingStore
import de.dsadm.klartext.stt.meeting.MeetingTranscriber
import de.dsadm.klartext.llm.DeviceModelFiles
import de.dsadm.klartext.llm.GemmaOnDevice
import de.dsadm.klartext.meeting.MeetingControl
import de.dsadm.klartext.meeting.Meetings
import de.dsadm.klartext.meeting.ServiceMeetingControl
import de.dsadm.klartext.meeting.StoreArchive
import de.dsadm.klartext.meeting.Summaries
import de.dsadm.klartext.stt.file.AudioFileTranscriber
import de.dsadm.klartext.stt.model.ModelFiles
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.share.FileSharedAudio
import de.dsadm.klartext.share.SharedAudio
import de.dsadm.klartext.text.Klartext
import de.dsadm.klartext.ui.dictations.RecognizerSource
import de.dsadm.klartext.ui.labor.LaborUmgebung
import de.dsadm.klartext.ui.meetings.MeetingModels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun meetingControl(control: ServiceMeetingControl): MeetingControl = control

    @Provides
    fun sharedAudio(audio: FileSharedAudio): SharedAudio = audio

    /** The speech model (Parakeet), seen through the seam. */
    @Provides
    fun speechModelFiles(store: ModelStore): ModelFiles = store

    @Provides
    fun errorRecorder(crashLog: CrashLog): ErrorRecorder = crashLog

    @Provides
    fun deviceModelFiles(gemma: GemmaOnDevice): DeviceModelFiles = gemma

    @Provides
    fun meetingModels(speech: ModelStore, transcriber: MeetingTranscriber): MeetingModels =
        MeetingModels(speech, transcriber.speakerStore)

    @Provides
    @Singleton
    fun modelStore(@ApplicationContext context: Context): ModelStore = ModelStore(context)

    @Provides
    @Singleton
    fun recognizerProvider(store: ModelStore): RecognizerProvider = RecognizerProvider(store)

    /** Long audio files (shared voice messages); owns the separate Silero VAD model store. */
    @Provides
    @Singleton
    fun audioFileTranscriber(
        @ApplicationContext context: Context,
        recognizers: RecognizerProvider,
    ): AudioFileTranscriber = AudioFileTranscriber(context, recognizers)

    @Provides
    @Singleton
    fun settingsRepository(@ApplicationContext context: Context, failures: SaveFailures): SettingsRepository =
        SettingsRepository(context, failures)

    /** Settings and Verlauf that could not be saved; MainActivity tells the user. */
    @Provides
    @Singleton
    fun saveFailures(crashLog: CrashLog): SaveFailures = SaveFailures(crashLog::record)

    @Provides
    @Singleton
    fun gemmaOnDevice(@ApplicationContext context: Context): GemmaOnDevice = GemmaOnDevice(context)

    @Provides
    @Singleton
    fun providers(@ApplicationContext context: Context, gemma: GemmaOnDevice): Providers =
        Providers(ProviderKeyStore(context), onDevice = gemma)

    /** Hidden lab for the local model (Ticket 15). */
    @Provides
    @Singleton
    fun laborUmgebung(@ApplicationContext context: Context, gemma: GemmaOnDevice): LaborUmgebung =
        LaborUmgebung.android(context, gemma)

    /** Heard text to finished text, for the keyboard, Teilen and Meeting. */
    @Provides
    @Singleton
    fun klartext(settings: SettingsRepository, providers: Providers, crashLog: CrashLog): Klartext = Klartext(
        settings = settings::current,
        chatClient = { config -> withContext(Dispatchers.IO) { providers.client(config) } },
        recordError = crashLog::record,
    )

    @Provides
    @Singleton
    fun crashLog(@ApplicationContext context: Context): CrashLog = CrashLog(context)

    @Provides
    @Singleton
    fun historyStore(@ApplicationContext context: Context, failures: SaveFailures): HistoryStore = HistoryStore(context, failures)

    @Provides
    @Singleton
    fun keptDictations(@ApplicationContext context: Context): KeptDictations = KeptDictations(context)

    @Provides
    fun recognizerSource(recognizers: RecognizerProvider): RecognizerSource =
        RecognizerSource { withContext(Dispatchers.IO) { recognizers.get() } }

    @Provides
    @Singleton
    fun meetingStore(@ApplicationContext context: Context): MeetingStore = MeetingStore(context)

    /** Meeting transcripts with speakers; owns the separate speaker model store. */
    @Provides
    @Singleton
    fun meetingTranscriber(
        @ApplicationContext context: Context,
        store: MeetingStore,
        recognizers: RecognizerProvider,
    ): MeetingTranscriber = MeetingTranscriber(store, recognizers, MeetingTranscriber.speakerModelStore(context))

    /** Meeting summaries through the user's Anbieter, with its own patient client for long texts. */
    @Provides
    @Singleton
    fun summaries(store: MeetingStore, settings: SettingsRepository, providers: Providers, crashLog: CrashLog): Summaries = Summaries(
        archive = StoreArchive(store),
        settings = settings::current,
        chatClient = { config -> withContext(Dispatchers.IO) { providers.patientClient(config) } },
        recordError = crashLog::record,
    )

    /** Saved Meetings from open to Abschrift; one instance, so renames save in order app-wide. */
    @Provides
    @Singleton
    fun meetings(
        store: MeetingStore,
        transcriber: MeetingTranscriber,
        klartext: Klartext,
        settings: SettingsRepository,
        crashLog: CrashLog,
    ): Meetings = Meetings(
        archive = StoreArchive(store),
        transcribe = transcriber::transcribe,
        klartext = klartext,
        keepAudio = { settings.current().keepMeetingAudio },
        recordError = crashLog::record,
    )
}
