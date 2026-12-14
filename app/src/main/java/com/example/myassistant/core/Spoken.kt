package com.example.myassistant.core

object Spoken {
    const val DIDNT_CATCH = "I didn't catch that."
    const val BUSY = "I'm busy right now. Try again in a moment."
    const val STT_UNAVAILABLE = "On-device speech recognition is unavailable. You can type a command instead."
    const val NEED_MIC = "Allow microphone access for Jarvis to use voice, or type instead."
    const val NETWORK = "I can't reach the internet right now."
    const val OFFLINE = "I'm offline right now. I can still do timers, notes, and calls."
    const val CANCELLED = "Okay, cancelled."
    const val OFFER_SEARCH = "I didn't get that. Want me to search the web for it?"
    fun needPermission(what: String) = "I need permission to $what. Tap allow, then ask me again."
    fun failed(skill: String) = "Sorry, something went wrong with $skill."
}
