package applet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*

/**
 * Whether the phone has a connection. Without one the website is left as it is: it still holds everything the reader
 * is looking at, and loading it again would only lose that.
 */
@Stable
class Net(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    var on by mutableStateOf(manager.activeNetwork != null)
        private set
    var wifi by mutableStateOf(manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true)
        private set

    val unmetered get() = wifi && on && !manager.isActiveNetworkMetered

    /** Goes up each time the connection is back, for whatever could not be fetched meanwhile. */
    var round by mutableIntStateOf(0)
        private set
    private val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { if (!on) { on = true; round++ } }
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            wifi = networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }
        override fun onLost(network: Network) { wifi = false; on = false }
    }

    init { manager.registerDefaultNetworkCallback(watch, Handler(Looper.getMainLooper())) }

    fun close() = manager.unregisterNetworkCallback(watch)
}
