package de.dsadm.klartext.stt.meeting

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Why the last meeting recording ended or didn't start. */
enum class MeetingEnd { USER, LIMIT, STORAGE_FULL, MIC_BUSY, MIC_LOST, FAILED }

sealed interface MeetingState {
    /** Nothing is recording; [ended] tells the screen how the last attempt finished. */
    data class Idle(val ended: MeetingEnd? = null) : MeetingState

    /** The service is starting the microphone. */
    data object Starting : MeetingState

    /** [silenced]: Android currently hands us silence, e.g. during a phone call. */
    data class Recording(val id: String, val startedAt: Long, val elapsedMillis: Long, val silenced: Boolean = false) : MeetingState
}

/**
 * The one place that knows whether a meeting is being recorded. The meeting service writes,
 * the screen and the keyboard (same process) read. A recording can only start from [MeetingState.Idle].
 */
object MeetingRecording {
    private val mutableState = MutableStateFlow<MeetingState>(MeetingState.Idle())
    val state: StateFlow<MeetingState> = mutableState.asStateFlow()

    /** True while the microphone belongs to a meeting; the keyboard then reports it as busy. */
    val isActive: Boolean get() = state.value !is MeetingState.Idle

    /** Claims the microphone for a new meeting; false when one is already starting or running. */
    fun claim(): Boolean {
        while (true) {
            val current = mutableState.value
            if (current !is MeetingState.Idle) return false
            if (mutableState.compareAndSet(current, MeetingState.Starting)) return true
        }
    }

    internal fun recording(id: String, startedAt: Long, elapsedMillis: Long, silenced: Boolean) {
        mutableState.value = MeetingState.Recording(id, startedAt, elapsedMillis, silenced)
    }

    fun ended(reason: MeetingEnd) {
        mutableState.value = MeetingState.Idle(reason)
    }

    /** The screen showed the message about the last end. */
    fun acknowledge() {
        val current = mutableState.value
        if (current is MeetingState.Idle && current.ended != null) mutableState.compareAndSet(current, MeetingState.Idle())
    }
}
