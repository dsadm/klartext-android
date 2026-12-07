package de.dsadm.klartext.ime.ui

import androidx.annotation.StringRes
import de.dsadm.klartext.core.Mode

/** Everything the keyboard shows. Strings are resource ids, resolved in the UI. */
data class KeyboardState(
    val mode: Mode = Mode.WOERTLICH,
    val phase: Phase = Phase.IDLE,
    val dictationAllowed: Boolean = true,
    @StringRes val message: Int? = null,
) {
    enum class Phase { IDLE, LISTENING, WORKING }
}
