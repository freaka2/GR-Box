package io.github.freaka2.grbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

/** Joins the camera's network for this app only: the phone keeps its mobile data. */
class CameraWifi(context: Context, private val onLost: () -> Unit) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var network: Network? = null

    // Without it, Android lets the Wi-Fi chip doze between packets, which slows transfers down.
    // Low latency only works with the screen on; the other mode takes over on Android 10 to 13.
    @Suppress("DEPRECATION")
    private val locks = listOf(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, WifiManager.WIFI_MODE_FULL_HIGH_PERF).map {
        context.getSystemService(WifiManager::class.java)
            .createWifiLock(it, "GR-Box:import")
            .apply { setReferenceCounted(false) }
    }

    /** The phone already uses a Wi-Fi network, which many phones have to leave to join the camera. */
    fun isOnAnotherNetwork(): Boolean =
        manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    /** With the camera's [address], Android skips its dialog if the user has already accepted this camera. */
    suspend fun connect(credentials: WifiCredentials, address: String? = null): Network {
        disconnect()
        val specifier = try {
            WifiNetworkSpecifier.Builder()
                .setSsid(credentials.ssid)
                .setWpa2Passphrase(credentials.passphrase)
                .apply { if (address != null) setBssid(MacAddress.fromString(address)) }
                .build()
        } catch (e: IllegalArgumentException) {
            throw IOException("Nom ou mot de passe Wi-Fi invalide", e)
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        val result = CompletableDeferred<Network>()
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                result.complete(network)
            }

            override fun onUnavailable() {
                result.completeExceptionally(IOException("Connexion au Wi-Fi de l'appareil refusée ou impossible"))
            }

            override fun onLost(network: Network) {
                if (callback === this) this@CameraWifi.onLost()
            }
        }
        callback = networkCallback
        manager.requestNetwork(request, networkCallback, if (address != null) KNOWN_TIMEOUT_MS else TIMEOUT_MS)
        return result.await().also { network = it }
    }

    fun setFullSpeed(enabled: Boolean) = locks.forEach { if (enabled) it.acquire() else it.release() }

    /** Link quality, to tell a weak signal from a slow camera. Null before Android 12. */
    fun describeLink(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val info = network?.let(manager::getNetworkCapabilities)?.transportInfo as? WifiInfo ?: return null
        return "Liaison ${info.rxLinkSpeedMbps} Mbit/s, ${info.frequency} MHz, ${info.rssi} dBm"
    }

    fun disconnect() {
        callback?.let(manager::unregisterNetworkCallback)
        callback = null
        network = null
    }

    private companion object {
        const val KNOWN_TIMEOUT_MS = 20_000
        const val TIMEOUT_MS = 60_000 // Includes the time to accept Android's dialog.
    }
}
