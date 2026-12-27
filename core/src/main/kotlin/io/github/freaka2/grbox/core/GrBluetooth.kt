package io.github.freaka2.grbox.core

import java.util.UUID

/**
 * Bluetooth LE identifiers used by the GR III / GR IIIx.
 *
 * Unofficial. Sources: dm-zharov/ricoh-gr-bluetooth-api and
 * CursedHardware/ricoh-wireless-protocol.
 */
object GrBluetooth {
    /** Bluetooth SIG company id found in the camera's advertising data. */
    const val COMPANY_ID = 0x065F

    val CAMERA_SERVICE: UUID = UUID.fromString("4B445988-CAA0-4DD3-941D-37B4F52ACA86")
    val BATTERY_LEVEL: UUID = UUID.fromString("875FC41D-4980-434C-A653-FD4A4D4410C4")

    val WLAN_SERVICE: UUID = UUID.fromString("F37F568F-9071-445D-A938-5441F2E82399")
    val NETWORK_TYPE: UUID = UUID.fromString("9111CDD0-9F01-45C4-A2D4-E09E8FB0424D")
    val SSID: UUID = UUID.fromString("90638E5A-E77D-409D-B550-78F7E1CA5AB4")
    val PASSPHRASE: UUID = UUID.fromString("0F38279C-FE9E-461B-8596-81287E8C9A81")

    const val NETWORK_OFF: Byte = 0
    const val NETWORK_ACCESS_POINT: Byte = 1

    fun looksLikeCamera(hasRicohManufacturerData: Boolean, name: String?): Boolean =
        hasRicohManufacturerData ||
            name != null && (name.startsWith("RICOH GR", ignoreCase = true) || name.startsWith("GR_"))

    /** Strings are UTF-8, possibly padded with NUL bytes. */
    fun decodeString(value: ByteArray): String =
        value.toString(Charsets.UTF_8).substringBefore('\u0000').trim()
}
