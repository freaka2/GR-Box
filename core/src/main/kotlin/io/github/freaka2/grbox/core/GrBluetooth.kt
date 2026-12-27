package io.github.freaka2.grbox.core

import java.util.UUID

/**
 * Bluetooth LE identifiers used by the GR III / GR IIIx.
 *
 * Unofficial. Sources: dm-zharov/ricoh-gr-bluetooth-api and
 * CursedHardware/ricoh-wireless-protocol. The wake-up sequence comes from
 * kaseyklimes/gr-sync.
 */
object GrBluetooth {
    /** Bluetooth SIG company id found in the camera's advertising data. */
    const val COMPANY_ID = 0x065F

    /** Advertised while the camera is on. */
    val INFORMATION_SERVICE: UUID = UUID.fromString("9A5ED1C5-74CC-4C50-B5B6-66A48E7CCFF1")

    /** Advertised while the camera is off with its Bluetooth set to "On anytime". */
    val BLUETOOTH_CONTROL_SERVICE: UUID = UUID.fromString("0F291746-0C80-4726-87A7-3C501FD3B4B6")

    val CAMERA_SERVICE: UUID = UUID.fromString("4B445988-CAA0-4DD3-941D-37B4F52ACA86")
    val CAMERA_POWER: UUID = UUID.fromString("B58CE84C-0666-4DE9-BEC8-2D27B27B3211")
    val OPERATION_MODE: UUID = UUID.fromString("1452335A-EC7F-4877-B8AB-0F72E18BB295")

    const val POWER_OFF: Byte = 0
    const val MODE_PLAYBACK: Byte = 1

    /** The camera is off, with only Bluetooth alive. */
    const val MODE_BLUETOOTH_ONLY: Byte = 2

    /** Transfers while the camera is off. Some GR III refuse to be put in this mode. */
    const val MODE_POWER_OFF_TRANSFER: Byte = 4

    val WLAN_SERVICE: UUID = UUID.fromString("F37F568F-9071-445D-A938-5441F2E82399")
    val NETWORK_TYPE: UUID = UUID.fromString("9111CDD0-9F01-45C4-A2D4-E09E8FB0424D")
    val SSID: UUID = UUID.fromString("90638E5A-E77D-409D-B550-78F7E1CA5AB4")
    val PASSPHRASE: UUID = UUID.fromString("0F38279C-FE9E-461B-8596-81287E8C9A81")

    const val NETWORK_OFF: Byte = 0
    const val NETWORK_ACCESS_POINT: Byte = 1

    fun looksLikeCamera(hasRicohManufacturerData: Boolean, name: String?, services: List<UUID>): Boolean =
        hasRicohManufacturerData ||
            INFORMATION_SERVICE in services ||
            BLUETOOTH_CONTROL_SERVICE in services ||
            name != null && (name.startsWith("RICOH GR", ignoreCase = true) || name.startsWith("GR_"))

    /** Strings are UTF-8, possibly padded with NUL bytes. */
    fun decodeString(value: ByteArray): String =
        value.toString(Charsets.UTF_8).substringBefore('\u0000').trim()
}
