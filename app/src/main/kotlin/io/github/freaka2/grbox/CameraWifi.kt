package io.github.freaka2.grbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

/** Joins the camera's network for this app only: the phone keeps its mobile data. */
class CameraWifi(context: Context, private val onLost: () -> Unit) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    suspend fun connect(credentials: WifiCredentials): Network {
        disconnect()
        val specifier = try {
            WifiNetworkSpecifier.Builder()
                .setSsid(credentials.ssid)
                .setWpa2Passphrase(credentials.passphrase)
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
        manager.requestNetwork(request, networkCallback, TIMEOUT_MS)
        return result.await()
    }

    fun disconnect() {
        callback?.let(manager::unregisterNetworkCallback)
        callback = null
    }

    private companion object {
        const val TIMEOUT_MS = 60_000 // Includes the time to accept Android's dialog.
    }
}
