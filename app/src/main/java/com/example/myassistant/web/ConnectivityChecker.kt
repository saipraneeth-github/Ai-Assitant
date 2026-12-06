package com.example.myassistant.web

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Tracks whether the device currently has internet (T-042). Uses a default-network callback to stay
 * current, seeded by a synchronous check so the first turn is correct. Application-scoped (created
 * once in AppContainer), so the callback lives for the app's lifetime.
 */
class ConnectivityChecker(context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Volatile
    private var online: Boolean = checkNow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { online = checkNow() }
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            online = hasValidatedInternet(networkCapabilities)
        }
        override fun onLost(network: Network) { online = checkNow() }
    }

    init {
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    fun isOnline(): Boolean {
        val current = checkNow()
        online = current
        return current
    }

    private fun checkNow(): Boolean {
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return hasValidatedInternet(caps)
    }

    private fun hasValidatedInternet(caps: NetworkCapabilities): Boolean =
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
