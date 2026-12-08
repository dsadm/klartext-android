package de.dsadm.klartext.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.ime.ui.label

/** The mode names shown on the keyboard pills, so app and keyboard always match. */
@Composable
fun modeLabel(mode: Mode): String = stringResource(mode.label)
