package de.dsadm.klartext.ui.setup

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dsadm.klartext.core.setup.SetupFacts
import de.dsadm.klartext.ime.KlartextImeService
import de.dsadm.klartext.stt.model.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Reads the setup state from the system. Never cached: users change these in system settings.
 * Runs on IO: a binder call to the input method service, secure settings, prefs and file checks.
 */
class SetupFactsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelStore: ModelStore,
    private val providerConfigured: ProviderConfiguredCheck,
) {
    private val imeComponent = ComponentName(context, KlartextImeService::class.java)

    suspend fun read(): SetupFacts = withContext(Dispatchers.IO) {
        val imm = context.getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.component == imeComponent }
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val selected = current?.let(ComponentName::unflattenFromString) == imeComponent
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        SetupFacts(
            keyboardEnabled = enabled,
            keyboardSelected = selected,
            microphoneAllowed = mic,
            modelReady = modelStore.isReady,
            providerConfigured = providerConfigured(),
        )
    }
}
