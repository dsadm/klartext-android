package de.dsadm.klartext.ui.setup

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.setup.SetupStep
import de.dsadm.klartext.designsystem.KlartextColors
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import kotlinx.coroutines.delay

@Composable
fun SetupScreen(
    onUp: () -> Unit,
    onModel: () -> Unit,
    onProvider: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel(),
) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // System settings and the keyboard picker change the state outside the app: re-read while visible.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.aktualisieren()
                delay(1_000)
            }
        }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val activity = context as? Activity
        val permanent = !granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        viewModel.mikrofonAbgelehnt(permanent)
    }

    SetupInhalt(
        zustand = zustand,
        onUp = onUp,
        onStep = { step ->
            when (step) {
                SetupStep.ENABLE_KEYBOARD -> context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                SetupStep.SELECT_KEYBOARD -> context.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
                SetupStep.MICROPHONE -> if (zustand.mikrofonGesperrt) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                } else {
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                SetupStep.MODEL -> onModel()
                SetupStep.PROVIDER -> onProvider()
            }
        },
    )
}

@Composable
fun SetupInhalt(zustand: SetupZustand, onUp: () -> Unit, onStep: (SetupStep) -> Unit) {
    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.setup_title)) }, onUp = onUp) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "intro") {
                Text(
                    stringResource(if (zustand.bereit) R.string.setup_ready else R.string.setup_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                )
            }
            val next = zustand.offen.firstOrNull()
            items(SetupStep.entries, key = { it.name }) { step ->
                StepCard(
                    step = step,
                    number = step.ordinal + 1,
                    done = step !in zustand.offen,
                    isNext = step == next,
                    micBlocked = zustand.mikrofonGesperrt,
                    onClick = { onStep(step) },
                )
            }
        }
    }
}

@Composable
private fun StepCard(step: SetupStep, number: Int, done: Boolean, isNext: Boolean, micBlocked: Boolean, onClick: () -> Unit) {
    val (title, text, action) = when (step) {
        SetupStep.ENABLE_KEYBOARD -> Triple(R.string.setup_enable_title, R.string.setup_enable_text, R.string.setup_enable_action)
        SetupStep.SELECT_KEYBOARD -> Triple(R.string.setup_select_title, R.string.setup_select_text, R.string.setup_select_action)
        SetupStep.MICROPHONE -> Triple(
            R.string.setup_mic_title,
            if (micBlocked) R.string.setup_mic_blocked else R.string.setup_mic_text,
            if (micBlocked) R.string.setup_mic_settings else R.string.setup_mic_action,
        )
        SetupStep.MODEL -> Triple(R.string.setup_model_title, R.string.setup_model_text, R.string.setup_model_action)
        SetupStep.PROVIDER -> Triple(R.string.setup_provider_title, R.string.setup_provider_text, R.string.setup_provider_action)
    }
    Card(
        shape = KlartextShapes.Karte,
        colors = CardDefaults.cardColors(
            containerColor = if (isNext) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = if (isNext) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.setup_step_title, number, stringResource(title)),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                when {
                    done -> stringResource(R.string.setup_done)
                    !step.required -> stringResource(R.string.setup_optional, stringResource(text))
                    else -> stringResource(text)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!done) {
                if (isNext) {
                    // The highlighted card is yellow in both themes, so its button is always ink.
                    Button(
                        onClick = onClick,
                        colors = ButtonDefaults.buttonColors(containerColor = KlartextColors.Tinte, contentColor = KlartextColors.Papier),
                    ) { Text(stringResource(action)) }
                } else {
                    OutlinedButton(onClick = onClick) { Text(stringResource(action)) }
                }
            }
        }
    }
}
