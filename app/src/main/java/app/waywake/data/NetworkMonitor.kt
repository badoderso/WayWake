// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe wrapper around [ConnectivityManager.NetworkCallback].
 *
 * Exposes the current internet reachability as a [StateFlow] so UI and
 * services can react to connectivity changes without polling. All public
 * methods are safe to call from any thread; [start]/[stop] are synchronized.
 */
class NetworkMonitor(context: Context) {

    private val appContext = context.applicationContext

    private val connectivityManager: ConnectivityManager? = try {
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    } catch (_: Exception) {
        null
    }

    private val _isOnline = MutableStateFlow(checkNow())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    @Volatile
    private var running = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) = refresh()
    }

    private fun refresh() {
        _isOnline.value = checkNow()
    }

    /** Registers the default-network callback. Safe to call repeatedly. */
    @Synchronized
    fun start() {
        if (running) return
        val manager = connectivityManager ?: return
        running = try {
            manager.registerDefaultNetworkCallback(callback)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        refresh()
    }

    /** Unregisters the callback. Safe to call repeatedly and from any thread. */
    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        try {
            connectivityManager?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Already unregistered or provider died: nothing to do.
        }
    }

    /**
     * Synchronously checks whether the active network has validated internet.
     * Returns false on missing permissions, dead providers or old APIs.
     */
    fun checkNow(): Boolean {
        val manager = connectivityManager ?: return false
        return try {
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }
}
