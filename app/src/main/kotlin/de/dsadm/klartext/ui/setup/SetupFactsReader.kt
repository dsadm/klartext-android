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
import javax.inject.Inject

/** Reads the setup state from the system. Never cached: users change these in system settings. */
class SetupFactsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelStore: ModelStore,
) {
    private val imeComponent = ComponentName(context, KlartextImeService::class.java)

    fun read(providerConfigured: Boolean): SetupFacts {
        val imm = context.getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.component == imeComponent }
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val selected = current?.let(ComponentName::unflattenFromString) == imeComponent
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return SetupFacts(
            keyboardEnabled = enabled,
            keyboardSelected = selected,
            microphoneAllowed = mic,
            modelReady = modelStore.isReady,
            providerConfigured = providerConfigured,
        )
    }
}
