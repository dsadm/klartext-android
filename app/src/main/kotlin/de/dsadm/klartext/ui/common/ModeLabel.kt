package de.dsadm.klartext.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.dsadm.klartext.R
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.ime.ui.label

/** The mode names shown on the keyboard pills, so app and keyboard always match. */
@Composable
fun modeLabel(mode: Mode): String = mode.label()

/** The mode of a history entry. An own mode is named as it was then, also after it was deleted. */
@Composable
fun modeLabel(entry: HistoryEntry): String =
    Mode.find(entry.modeId, emptyList())?.label() ?: entry.modeName ?: stringResource(R.string.mode_own)
