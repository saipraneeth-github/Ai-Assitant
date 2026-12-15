package com.example.myassistant

/** Main and Share may overlap, including two activity instances during a transition.
 * Store opaque tokens, never Activity references. Accessed from the UI and inference threads.
 */
internal class PreviewForeground {
    private val owners = mutableSetOf<Any>()
    val resumed: Boolean get() = synchronized(owners) { owners.isNotEmpty() }

    fun update(token: Any, resumed: Boolean) {
        synchronized(owners) {
            if (resumed) owners.add(token) else owners.remove(token)
        }
    }
}
