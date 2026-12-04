package com.example.myassistant.core

internal enum class VoicePhase {
    IDLE_WAKEWORD, LISTENING_STT, PROCESSING, EXECUTING, SPEAKING,
}
