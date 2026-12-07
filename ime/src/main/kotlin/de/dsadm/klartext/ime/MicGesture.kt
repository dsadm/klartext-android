package de.dsadm.klartext.ime

/**
 * Turns presses on the microphone button into start/stop decisions.
 *
 * Hold mode: press starts, release stops. Tap mode: a press released within
 * [holdThresholdMillis] keeps recording; the next press stops it.
 */
class MicGesture(private val holdThresholdMillis: Long = 350) {
    enum class Action { START, STOP, NONE }

    private enum class State { IDLE, PRESSED, TAP_LISTENING, STOPPING }

    private var state = State.IDLE
    private var pressedAt = 0L

    fun press(atMillis: Long): Action = when (state) {
        State.IDLE -> {
            state = State.PRESSED
            pressedAt = atMillis
            Action.START
        }
        State.TAP_LISTENING -> {
            state = State.STOPPING
            Action.STOP
        }
        State.PRESSED, State.STOPPING -> Action.NONE
    }

    fun release(atMillis: Long): Action = when (state) {
        State.PRESSED ->
            if (atMillis - pressedAt < holdThresholdMillis) {
                state = State.TAP_LISTENING
                Action.NONE
            } else {
                state = State.IDLE
                Action.STOP
            }
        State.STOPPING -> {
            state = State.IDLE
            Action.NONE
        }
        State.IDLE, State.TAP_LISTENING -> Action.NONE
    }

    /** Stops a running recording from outside, e.g. when the keyboard closes. */
    fun cancel(): Action {
        val wasRecording = state == State.PRESSED || state == State.TAP_LISTENING
        state = State.IDLE
        return if (wasRecording) Action.STOP else Action.NONE
    }
}
