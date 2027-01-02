package de.dsadm.klartext.ime.ui

import androidx.annotation.StringRes
import de.dsadm.klartext.core.Mode

/** Everything the keyboard shows. Strings are resource ids, resolved in the UI. */
data class KeyboardState(
    val mode: Mode = Mode.WOERTLICH,
    /** The pills: built-in modes, then the user's own. */
    val modes: List<Mode> = Mode.builtIn,
    val phase: Phase = Phase.IDLE,
    val dictationAllowed: Boolean = true,
    val hint: Hint? = null,
    /** Waiting for the Schreibschritt: a tap on the mic inserts the verbatim text instead. */
    val skippable: Boolean = false,
) {
    enum class Phase { IDLE, LISTENING, WORKING }
}

/**
 * A screen timeout closes the keyboard, and a closed keyboard drops the dictation it was recording;
 * one it was writing ends on the clipboard. So the screen stays on until the text is in.
 */
val KeyboardState.Phase.keepsScreenOn: Boolean get() = this != KeyboardState.Phase.IDLE

/** One sentence under the mic button. With a [target], tapping it opens that place in the app. */
data class Hint(@StringRes val text: Int, val target: AppTarget? = null)

/** Where in the Klartext app a hint leads. Passed to the app as [EXTRA]. */
enum class AppTarget {
    SETUP,
    PROVIDER,
    /** The recordings kept after a failed recognition. */
    DICTATIONS,
    ;

    companion object {
        const val EXTRA = "de.dsadm.klartext.OPEN"
    }
}
