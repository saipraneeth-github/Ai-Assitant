package com.example.myassistant.core

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Identifies the initial hands-free command capture. */
internal object WakeCommandCapture : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<WakeCommandCapture>
}
