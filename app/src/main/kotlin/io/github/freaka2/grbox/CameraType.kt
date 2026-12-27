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

    fun network(type: CameraType): WifiCredentials? {
        val ssid = preferences.getString("ssid-${type.name}", null) ?: return null
        val passphrase = preferences.getString("passphrase-${type.name}", null) ?: return null
        return WifiCredentials(ssid, passphrase)
    }

    fun remember(type: CameraType, network: WifiCredentials) = preferences.edit {
        putString("ssid-${type.name}", network.ssid)
        putString("passphrase-${type.name}", network.passphrase)
    }
}
