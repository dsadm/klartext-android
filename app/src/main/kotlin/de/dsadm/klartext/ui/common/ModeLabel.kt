package de.dsadm.klartext.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.ime.R as ImeR

/** The mode names shown on the keyboard pills, so app and keyboard always match. */
@Composable
fun modeLabel(mode: Mode): String = stringResource(
    when (mode) {
        Mode.WOERTLICH -> ImeR.string.mode_woertlich
        Mode.SAUBER -> ImeR.string.mode_sauber
        Mode.GELASSEN -> ImeR.string.mode_gelassen
        Mode.LOCKER -> ImeR.string.mode_locker
    },
)
