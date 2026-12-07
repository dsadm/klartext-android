package de.dsadm.klartext.ime.ui

import androidx.annotation.StringRes
import de.dsadm.klartext.core.Mode

/** Everything the keyboard shows. Strings are resource ids, resolved in the UI. */
data class KeyboardState(
    val mode: Mode = Mode.WOERTLICH,
    val phase: Phase = Phase.IDLE,
    val dictationAllowed: Boolean = true,
    val hint: Hint? = null,
) {
    enum class Phase { IDLE, LISTENING, WORKING }
}

/** One sentence under the mic button. With a [target], tapping it opens that place in the app. */
data class Hint(@StringRes val text: Int, val target: AppTarget? = null)

/** Where in the Klartext app a hint leads. Passed to the app as [EXTRA]. */
enum class AppTarget {
    SETUP,
    PROVIDER,
    ;

    companion object {
        const val EXTRA = "de.dsadm.klartext.OPEN"
    }
}
