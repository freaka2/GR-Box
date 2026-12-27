package io.github.freaka2.grbox

import android.content.Context
import androidx.core.content.edit

enum class CameraType(val label: String, val shortName: String, val hasBluetooth: Boolean) {
    GR("Ricoh GR", "GR", hasBluetooth = true),
    KF("Pentax KF", "KF", hasBluetooth = false),
}

/** Remembers the last camera used, and the networks typed in by hand. */
class CameraSettings(context: Context) {
    private val preferences = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

    var type: CameraType
        get() = CameraType.entries.firstOrNull { it.name == preferences.getString("type", null) } ?: CameraType.GR
        set(value) = preferences.edit { putString("type", value.name) }

    /** For the button that imports everything new. */
    var jpegOnly: Boolean
        get() = preferences.getBoolean("jpeg-only", false)
        set(value) = preferences.edit { putBoolean("jpeg-only", value) }

    fun network(type: CameraType): WifiCredentials? {
        val ssid = preferences.getString("ssid-${type.name}", null) ?: return null
        val passphrase = preferences.getString("passphrase-${type.name}", null) ?: return null
        return WifiCredentials(ssid, passphrase)
    }

    /** Wi-Fi address of the camera whose network is [ssid]. */
    fun address(ssid: String): String? =
        preferences.getString("address-$ssid", null)?.takeIf { preferences.getInt("failures-$ssid", 0) < MAX_FAILURES }

    fun rememberAddress(ssid: String, address: String) = preferences.edit { putString("address-$ssid", address) }

    /** An address that keeps failing would only slow connections down. */
    fun noteAddress(ssid: String, worked: Boolean) = preferences.edit {
        putInt("failures-$ssid", if (worked) 0 else preferences.getInt("failures-$ssid", 0) + 1)
    }

    fun remember(type: CameraType, network: WifiCredentials) = preferences.edit {
        putString("ssid-${type.name}", network.ssid)
        putString("passphrase-${type.name}", network.passphrase)
    }

    private companion object {
        const val MAX_FAILURES = 2
    }
}
