package de.dsadm.klartext.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ai.EmojiTextSettings.EmojiDensity
import de.dsadm.klartext.core.ai.TextImprovementSettings.TextTone
import de.dsadm.klartext.core.support.GermanVariant
import de.dsadm.klartext.core.text.TermReplacement
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(
    "settings",
    corruptionHandler = SettingsRepository.corruptionHandler,
)

/** The user's dictionary: spellings for names and terms, plus fixed replacements. */
data class Dictionary(
    val terms: List<String> = emptyList(),
    val replacements: List<TermReplacement> = emptyList(),
)

/** Everything the keyboard needs from the settings, read in one go. */
data class DictationSettings(
    val dictionary: Dictionary = Dictionary(),
    val germanVariant: GermanVariant = GermanVariant.AUTOMATIC,
    val removeFillerWords: Boolean = true,
    /** The modes the user made, in the order they were added. */
    val customModes: List<Mode.Custom> = emptyList(),
    val defaultMode: Mode = Mode.WOERTLICH,
    /** Package name → mode, e.g. WhatsApp → Locker. */
    val appModes: Map<String, Mode> = emptyMap(),
    /** The user's own AI provider for Sauber, Gelassen and Locker; null until set up. The key is stored separately. */
    val provider: ProviderConfig? = null,
    /** How many emojis Locker adds; null: Locker is a casual tone without emojis. */
    val lockerEmojis: EmojiDensity? = EmojiDensity.MITTEL,
    /** The tone Sauber writes in. */
    val sauberTone: TextTone = TextTone.NEUTRAL,
    /** Keep the last texts for seven days, encrypted on this device. Off unless the user turns it on. */
    val historyEnabled: Boolean = false,
    /** Keep a meeting's audio after its transcript is done. Off: the audio is deleted then. */
    val keepMeetingAudio: Boolean = false,
    /** Who the user agreed to send meeting transcripts to; see [allowsMeetings]. */
    val meetingConsent: String? = null,
) {
    /**
     * Whether meeting transcripts may go to [config]: with the user's consent for exactly this
     * provider and address, or when the model is on the device and nothing leaves it.
     */
    fun allowsMeetings(config: ProviderConfig): Boolean =
        config.kind == ProviderKind.ON_DEVICE || meetingConsent == consentId(config)

    /** Every mode to choose from: the built-in ones, then the user's own. */
    val modes: List<Mode> get() = Mode.builtIn + customModes

    companion object {
        /** The provider and where it is; another model at the same place needs no new consent. */
        fun consentId(config: ProviderConfig): String = "${config.kind.name} ${config.baseUrl.trim().trimEnd('/')}"
    }
}

/**
 * Single source of truth for settings shared by the app and the keyboard. Everything that changes
 * them returns false instead of throwing when it could not be saved; [failures] tells the user.
 */
class SettingsRepository(private val store: DataStore<Preferences>, val failures: SaveFailures = SaveFailures()) {
    constructor(context: Context, failures: SaveFailures) : this(context.applicationContext.settingsStore, failures)
    private val json = Json { ignoreUnknownKeys = true }

    val settings: Flow<DictationSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::read)

    suspend fun current(): DictationSettings = settings.first()

    private suspend fun save(change: (MutablePreferences) -> Unit): Boolean = failures.attempt { store.edit { change(it) } }

    suspend fun setDictionary(dictionary: Dictionary): Boolean = updateDictionary { dictionary }

    /** Reads and writes in one step, so two quick changes both stay. */
    suspend fun updateDictionary(change: (Dictionary) -> Dictionary): Boolean = save {
        val current = read(it).dictionary
        val dictionary = change(current)
        if (dictionary != current) {
            it[TERMS] = json.encodeToString(ListSerializer(String.serializer()), dictionary.terms)
            it[REPLACEMENTS] = json.encodeToString(ListSerializer(TermReplacement.serializer()), dictionary.replacements)
        }
    }

    suspend fun setGermanVariant(variant: GermanVariant): Boolean = save { it[VARIANT] = variant.rawValue }

    suspend fun setRemoveFillerWords(enabled: Boolean): Boolean = save { it[FILLERS] = enabled }

    suspend fun setDefaultMode(mode: Mode): Boolean = save { it[DEFAULT_MODE] = mode.id }

    /** Adds [mode], or replaces the one with its id in its place. */
    suspend fun saveCustomMode(mode: Mode.Custom): Boolean = save {
        val modes = customModes(it)
        val known = modes.any { m -> m.id == mode.id }
        it[CUSTOM_MODES] = json.encodeToString(customModesSerializer, if (known) modes.map { m -> if (m.id == mode.id) mode else m } else modes + mode)
    }

    /** Apps with this mode go back to the default mode; if it was the default itself, that becomes Wörtlich. */
    suspend fun deleteCustomMode(id: String): Boolean = save {
        it[CUSTOM_MODES] = json.encodeToString(customModesSerializer, customModes(it).filterNot { m -> m.id == id })
        if (it[DEFAULT_MODE] == id) it.remove(DEFAULT_MODE)
        val apps = storedAppModes(it)
        if (apps != null && id in apps.values) it[APP_MODES] = json.encodeToString(appModesSerializer, apps.filterValues { m -> m != id })
    }

    suspend fun setAppModes(modes: Map<String, Mode>): Boolean = updateAppModes { modes }

    /** Reads and writes in one step, so two quick changes both stay. */
    suspend fun updateAppModes(change: (Map<String, Mode>) -> Map<String, Mode>): Boolean = save {
        it[APP_MODES] = json.encodeToString(appModesSerializer, change(read(it).appModes).mapValues { (_, m) -> m.id })
    }

    /** Leaving the provider the user agreed to send meetings to ends that consent. */
    suspend fun setProvider(config: ProviderConfig?): Boolean = save {
        if (it[MEETING_CONSENT] != config?.let(DictationSettings::consentId)) it.remove(MEETING_CONSENT)
        if (config == null) it.remove(PROVIDER) else it[PROVIDER] = json.encodeToString(ProviderConfig.serializer(), config)
    }

    suspend fun setLockerEmojis(density: EmojiDensity?): Boolean = save { it[LOCKER_EMOJIS] = density?.id ?: EMOJIS_OFF }

    suspend fun setSauberTone(tone: TextTone): Boolean = save { it[SAUBER_TONE] = tone.id }

    suspend fun setHistoryEnabled(enabled: Boolean): Boolean = save { it[HISTORY] = enabled }

    suspend fun setKeepMeetingAudio(keep: Boolean): Boolean = save { it[KEEP_MEETING_AUDIO] = keep }

    /** The user agreed that meeting transcripts go to [config]. Replaces a consent for another provider. */
    suspend fun allowMeetings(config: ProviderConfig): Boolean = save { it[MEETING_CONSENT] = DictationSettings.consentId(config) }

    private fun customModes(prefs: Preferences): List<Mode.Custom> =
        prefs[CUSTOM_MODES]?.let { decodeOrNull { json.decodeFromString(customModesSerializer, it) } }.orEmpty()

    /** Package name → mode id; null when the user never changed them. */
    private fun storedAppModes(prefs: Preferences): Map<String, String>? =
        prefs[APP_MODES]?.let { decodeOrNull { json.decodeFromString(appModesSerializer, it) } }

    private fun read(prefs: Preferences): DictationSettings = customModes(prefs).let { own -> DictationSettings(
        customModes = own,
        dictionary = Dictionary(
            terms = prefs[TERMS]?.let { decodeOrNull { json.decodeFromString(ListSerializer(String.serializer()), it) } }.orEmpty(),
            replacements = prefs[REPLACEMENTS]
                ?.let { decodeOrNull { json.decodeFromString(ListSerializer(TermReplacement.serializer()), it) } }
                .orEmpty(),
        ),
        germanVariant = GermanVariant.entries.firstOrNull { it.rawValue == prefs[VARIANT] } ?: GermanVariant.AUTOMATIC,
        removeFillerWords = prefs[FILLERS] ?: true,
        defaultMode = Mode.find(prefs[DEFAULT_MODE], own) ?: Mode.WOERTLICH,
        // An app whose mode is gone opens in the default mode, like one without an assignment.
        appModes = storedAppModes(prefs)
            ?.mapNotNull { (pkg, id) -> Mode.find(id, own)?.let { pkg to it } }
            ?.toMap()
            ?: DEFAULT_APP_MODES,
        lockerEmojis = when (val stored = prefs[LOCKER_EMOJIS]) {
            null -> EmojiDensity.MITTEL
            EMOJIS_OFF -> null
            else -> EmojiDensity.entries.firstOrNull { it.id == stored } ?: EmojiDensity.MITTEL
        },
        sauberTone = TextTone.entries.firstOrNull { it.id == prefs[SAUBER_TONE] } ?: TextTone.NEUTRAL,
        historyEnabled = prefs[HISTORY] ?: false,
        keepMeetingAudio = prefs[KEEP_MEETING_AUDIO] ?: false,
        meetingConsent = prefs[MEETING_CONSENT],
        provider = prefs[PROVIDER]?.let { decodeOrNull { json.decodeFromString(ProviderConfig.serializer(), it) } },
    ) }

    private inline fun <T> decodeOrNull(block: () -> T): T? = try {
        block()
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        /** An unreadable file can't be rescued; starting over beats settings that can never be saved again. */
        val corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }

        private val TERMS = stringPreferencesKey("dictionary_terms")
        private val REPLACEMENTS = stringPreferencesKey("dictionary_replacements")
        private val VARIANT = stringPreferencesKey("german_variant")
        private val FILLERS = booleanPreferencesKey("remove_filler_words")
        private val DEFAULT_MODE = stringPreferencesKey("default_mode")
        private val CUSTOM_MODES = stringPreferencesKey("custom_modes")
        private val APP_MODES = stringPreferencesKey("app_modes")
        private val PROVIDER = stringPreferencesKey("provider")
        private val LOCKER_EMOJIS = stringPreferencesKey("locker_emojis")
        private val SAUBER_TONE = stringPreferencesKey("sauber_tone")
        private val HISTORY = booleanPreferencesKey("history_enabled")
        private val KEEP_MEETING_AUDIO = booleanPreferencesKey("keep_meeting_audio")
        private val MEETING_CONSENT = stringPreferencesKey("meeting_consent")
        private const val EMOJIS_OFF = "aus"
        private val customModesSerializer = ListSerializer(Mode.Custom.serializer())
        private val appModesSerializer = MapSerializer(String.serializer(), String.serializer())

        /** Sensible start: chats casual, mail clean. Users can change or remove each. */
        val DEFAULT_APP_MODES: Map<String, Mode> = mapOf(
            "com.whatsapp" to Mode.LOCKER,
            "org.telegram.messenger" to Mode.LOCKER,
            "org.thoughtcrime.securesms" to Mode.LOCKER,
            "com.google.android.gm" to Mode.SAUBER,
            "com.microsoft.office.outlook" to Mode.SAUBER,
        )
    }
}
