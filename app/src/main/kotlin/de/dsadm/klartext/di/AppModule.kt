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
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.stt.RecognizerProvider
import de.dsadm.klartext.stt.file.AudioFileTranscriber
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.ui.labor.LaborUmgebung
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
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
    fun settingsRepository(@ApplicationContext context: Context): SettingsRepository = SettingsRepository(context)

    @Provides
    @Singleton
    fun providers(@ApplicationContext context: Context): Providers = Providers(ProviderKeyStore(context))

    /** Hidden lab for the local model (Ticket 15). */
    @Provides
    @Singleton
    fun laborUmgebung(@ApplicationContext context: Context): LaborUmgebung = LaborUmgebung.android(context)

    @Provides
    @Singleton
    fun crashLog(@ApplicationContext context: Context): CrashLog = CrashLog(context)

    @Provides
    @Singleton
    fun historyStore(@ApplicationContext context: Context): HistoryStore = HistoryStore(context)
}
