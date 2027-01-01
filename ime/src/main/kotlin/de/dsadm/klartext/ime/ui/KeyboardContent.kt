package de.dsadm.klartext.ime.ui

import android.os.SystemClock
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.Fredoka
import de.dsadm.klartext.designsystem.KlartextColors
import de.dsadm.klartext.designsystem.KlartextIcons
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Callbacks of the keyboard. Times are `SystemClock.uptimeMillis()`. */
interface KeyboardActions {
    fun onModeSelected(mode: Mode)
    fun onMicPressed(atMillis: Long)
    fun onMicReleased(atMillis: Long)
    fun onSpace()
    fun onDelete()
    fun onSwitchKeyboard()
    fun onMessageClick()
}

@Composable
fun KeyboardContent(state: KeyboardState, actions: KeyboardActions, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(KlartextShapes.TastaturOben)
            .background(KlartextColors.Tinte)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ModePills(modes = state.modes, selected = state.mode, onSelect = actions::onModeSelected)
        Spacer(Modifier.height(12.dp))
        if (state.dictationAllowed) {
            MicArea(state, actions)
        } else {
            Text(
                text = stringResource(R.string.password_field),
                style = MaterialTheme.typography.bodyLarge,
                color = KlartextColors.Papier,
                textAlign = TextAlign.Center,
                modifier = Modifier.heightIn(min = 180.dp).padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Spacer(Modifier.height(12.dp))
        BottomRow(actions)
    }
}

@Composable
private fun ModePills(modes: List<Mode>, selected: Mode, onSelect: (Mode) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        modes.forEach { mode ->
            val active = mode.id == selected.id
            // The field may open in an own mode far to the right; show it instead of an unmarked row.
            val intoView = remember { BringIntoViewRequester() }
            LaunchedEffect(active) { if (active) intoView.bringIntoView() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .bringIntoViewRequester(intoView)
                    .widthIn(max = 200.dp)
                    .heightIn(min = 44.dp)
                    .clip(KlartextShapes.Pille)
                    .then(
                        if (active) Modifier.background(KlartextColors.Markergelb)
                        else Modifier.border(BorderStroke(1.5.dp, KlartextColors.GrauText), KlartextShapes.Pille),
                    )
                    .selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(mode) })
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = mode.label(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) KlartextColors.Tinte else KlartextColors.Papier,
                )
            }
        }
    }
}

/** The mode's name as on the pills; the app uses it too, so both always match. */
@Composable
fun Mode.label(): String = when (this) {
    Mode.BuiltIn.WOERTLICH -> stringResource(R.string.mode_woertlich)
    Mode.BuiltIn.SAUBER -> stringResource(R.string.mode_sauber)
    Mode.BuiltIn.GELASSEN -> stringResource(R.string.mode_gelassen)
    Mode.BuiltIn.LOCKER -> stringResource(R.string.mode_locker)
    is Mode.Custom -> name
}

@Composable
private fun MicArea(state: KeyboardState, actions: KeyboardActions) {
    val listening = state.phase == KeyboardState.Phase.LISTENING
    val buttonSize by animateDpAsState(if (listening) 104.dp else 88.dp, label = "mic")
    val ringWidth by animateDpAsState(if (listening) 6.dp else 0.dp, label = "ring")
    val currentActions by rememberUpdatedState(actions)
    val description = stringResource(
        when {
            listening -> R.string.mic_stop
            state.phase == KeyboardState.Phase.WORKING && state.skippable -> R.string.mic_skip
            state.phase == KeyboardState.Phase.WORKING -> R.string.mic_working
            else -> R.string.mic_start
        },
    )

    Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(buttonSize)
                .border(ringWidth, KlartextColors.Papier.copy(alpha = 0.35f), CircleShape)
                .padding(ringWidth)
                .clip(CircleShape)
                .background(KlartextColors.Markergelb)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        currentActions.onMicPressed(down.uptimeMillis)
                        val up = waitForUpOrCancellation()
                        currentActions.onMicReleased(up?.uptimeMillis ?: SystemClock.uptimeMillis())
                    }
                }
                .semantics {
                    role = Role.Button
                    contentDescription = description
                    // TalkBack: a double tap behaves like a short tap (start, then stop on the next one).
                    onClick {
                        val now = SystemClock.uptimeMillis()
                        currentActions.onMicPressed(now)
                        currentActions.onMicReleased(now)
                        true
                    }
                },
        ) {
            Icon(
                imageVector = if (listening) KlartextIcons.Stopp else KlartextIcons.Mikrofon,
                contentDescription = null,
                tint = KlartextColors.Tinte,
                modifier = Modifier.size(36.dp),
            )
        }
    }
    val status = when (state.phase) {
        KeyboardState.Phase.IDLE -> R.string.mic_idle
        KeyboardState.Phase.LISTENING -> R.string.mic_listening
        KeyboardState.Phase.WORKING -> if (state.skippable) R.string.mic_working_skippable else R.string.mic_working
    }
    Text(
        text = stringResource(status),
        fontFamily = Fredoka,
        style = MaterialTheme.typography.titleMedium,
        color = KlartextColors.Papier,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Text(
        text = stringResource(state.hint?.text ?: R.string.mic_hint_local),
        style = MaterialTheme.typography.labelSmall,
        color = if (state.hint != null) KlartextColors.Markergelb else KlartextColors.GrauAufTinte,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .then(
                if (state.hint?.target != null) {
                    Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = actions::onMessageClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun BottomRow(actions: KeyboardActions) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val abcDescription = stringResource(R.string.key_abc_description)
        Key(
            onClick = actions::onSwitchKeyboard,
            modifier = Modifier.widthIn(min = 64.dp).semantics { contentDescription = abcDescription },
        ) {
            Text(stringResource(R.string.key_abc), style = MaterialTheme.typography.labelLarge, color = KlartextColors.Papier)
        }
        val spaceDescription = stringResource(R.string.key_space)
        Key(
            onClick = actions::onSpace,
            modifier = Modifier.weight(1f).semantics { contentDescription = spaceDescription },
        ) {
            Text("klartext", fontFamily = Fredoka, style = MaterialTheme.typography.titleSmall, color = KlartextColors.GrauAufTinte)
        }
        RepeatingKey(onRepeat = actions::onDelete, modifier = Modifier.widthIn(min = 64.dp)) {
            Icon(KlartextIcons.Loeschen, contentDescription = stringResource(R.string.key_delete), tint = KlartextColors.Papier)
        }
    }
}

@Composable
private fun Key(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(KlartextShapes.Taste)
            .background(KlartextColors.Taste)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (waitForUpOrCancellation() != null) onClick()
                }
            }
            .semantics { onClick { onClick(); true } }
            .padding(horizontal = 16.dp),
    ) { content() }
}

/** Fires once on press, then repeats while held – like a hardware delete key. */
@Composable
private fun RepeatingKey(onRepeat: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val current by rememberUpdatedState(onRepeat)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(KlartextShapes.Taste)
            .background(KlartextColors.Taste)
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown()
                        current()
                        val repeater = launch {
                            delay(400)
                            while (true) {
                                current()
                                delay(60)
                            }
                        }
                        waitForUpOrCancellation()
                        repeater.cancel()
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { current(); true }
            }
            .padding(horizontal = 16.dp),
    ) { content() }
}

@Preview(widthDp = 360)
@Composable
private fun KeyboardPreview() {
    KlartextTheme(darkTheme = true) {
        KeyboardContent(KeyboardState(mode = Mode.SAUBER), PreviewActions)
    }
}

@Preview(widthDp = 360)
@Composable
private fun KeyboardListeningPreview() {
    KlartextTheme(darkTheme = true) {
        KeyboardContent(KeyboardState(phase = KeyboardState.Phase.LISTENING), PreviewActions)
    }
}

private object PreviewActions : KeyboardActions {
    override fun onModeSelected(mode: Mode) = Unit
    override fun onMicPressed(atMillis: Long) = Unit
    override fun onMicReleased(atMillis: Long) = Unit
    override fun onSpace() = Unit
    override fun onDelete() = Unit
    override fun onSwitchKeyboard() = Unit
    override fun onMessageClick() = Unit
}
