package speedtrack.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the phone is offline, for the map, as App/Connectivity.swift: it only watches the default
 * network through ConnectivityManager, and sends nothing. A change counts only once it lasts, as
 * [Settling] says. A network can exist and still carry no data, as with a weak signal at speed, and
 * this cannot tell.
 */
class Connectivity(context: Context) {
    var isOffline by mutableStateOf(false)
        private set

    private val manager: ConnectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    /** The state that counts, null before the first. */
    private var counted: Boolean? = null
    private var network: Network? = null
    private var pending: Runnable? = null

    /** Comes on the main thread, as everything here runs. */
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            this@Connectivity.network = network
            settle(offline = false)
        }

        override fun onLost(network: Network) {
            if (network != this@Connectivity.network) return
            this@Connectivity.network = null
            settle(offline = true)
        }
    }

    /** Starts watching. The default network as it is now counts at once. */
    fun start() {
        network = manager.activeNetwork
        settle(offline = network == null)
        manager.registerDefaultNetworkCallback(callback, handler)
    }

    fun stop() {
        manager.unregisterNetworkCallback(callback)
        pending?.let(handler::removeCallbacks)
        pending = null
    }

    private fun settle(offline: Boolean) {
        pending?.let(handler::removeCallbacks)
        pending = null
        val delay = Settling.delay(counted, offline) ?: return
        val change = Runnable {
            counted = offline
            isOffline = offline
        }
        if (delay == 0.0) {
            change.run()
        } else {
            pending = change
            handler.postDelayed(change, (delay * 1_000).toLong())
        }
    }
}
