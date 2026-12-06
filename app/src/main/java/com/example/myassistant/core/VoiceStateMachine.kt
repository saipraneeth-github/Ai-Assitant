package com.example.myassistant.core

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single authoritative voice lifecycle state machine for the entire app.
 *
 * Canonical cycle:
 * IDLE -> WAKE_LISTENING -> ACTIVE_LISTENING -> PROCESSING -> SPEAKING -> COOLDOWN -> IDLE/ACTIVE_LISTENING
 *
 * Push-to-talk may also enter ACTIVE_LISTENING directly from IDLE, and any active state may
 * safely recover to IDLE or WAKE_LISTENING on cancellation or error.
 */
enum class VoiceState {
    IDLE,
    WAKE_LISTENING,
    ACTIVE_LISTENING,
    PROCESSING,
    SPEAKING,
    COOLDOWN,
}

class VoiceStateMachine(initial: VoiceState = VoiceState.IDLE) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    val current: VoiceState
        get() = _state.value

    @Synchronized
    fun transitionTo(next: VoiceState, reason: String = ""): Boolean {
        val prev = _state.value
        if (prev == next) return true
        if (!isValidTransition(prev, next)) {
            Log.w(TAG, "rejected transition from=$prev to=$next reason=$reason")
            return false
        }
        _state.value = next
        Log.i(TAG, "state from=$prev to=$next${if (reason.isNotEmpty()) " reason=$reason" else ""}")
        return true
    }

    @Synchronized
    fun forceIdle(reason: String = "reset") {
        val prev = _state.value
        if (prev != VoiceState.IDLE) {
            _state.value = VoiceState.IDLE
            Log.i(TAG, "state force from=$prev to=IDLE reason=$reason")
        }
    }

    companion object {
        private const val TAG = "VoiceStateMachine"

        fun isValidTransition(from: VoiceState, to: VoiceState): Boolean = when (from) {
            VoiceState.IDLE -> to in setOf(
                VoiceState.WAKE_LISTENING,
                VoiceState.ACTIVE_LISTENING,
                VoiceState.PROCESSING,
                VoiceState.SPEAKING,
            )
            VoiceState.WAKE_LISTENING -> to in setOf(
                VoiceState.ACTIVE_LISTENING,
                VoiceState.SPEAKING,
                VoiceState.IDLE,
            )
            VoiceState.ACTIVE_LISTENING -> to in setOf(
                VoiceState.PROCESSING,
                VoiceState.SPEAKING,
                VoiceState.COOLDOWN,
                VoiceState.IDLE,
                VoiceState.WAKE_LISTENING,
            )
            VoiceState.PROCESSING -> to in setOf(
                VoiceState.SPEAKING,
                VoiceState.ACTIVE_LISTENING,
                VoiceState.COOLDOWN,
                VoiceState.IDLE,
                VoiceState.WAKE_LISTENING,
            )
            VoiceState.SPEAKING -> to in setOf(
                VoiceState.COOLDOWN,
                VoiceState.ACTIVE_LISTENING,
                VoiceState.IDLE,
                VoiceState.WAKE_LISTENING,
            )
            VoiceState.COOLDOWN -> to in setOf(
                VoiceState.IDLE,
                VoiceState.WAKE_LISTENING,
                VoiceState.ACTIVE_LISTENING,
            )
        }
    }
}
