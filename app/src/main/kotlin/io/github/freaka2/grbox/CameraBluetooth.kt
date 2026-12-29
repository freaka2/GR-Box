package io.github.freaka2.grbox

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.freaka2.grbox.core.GrBluetooth
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

data class WifiCredentials(val ssid: String, val passphrase: String)

/** Retrying would only ask the user again. */
private class PairingException(message: String) : IOException(message)

/** One GATT session with the camera. The UI must hold the Bluetooth permissions before using it. */
@SuppressLint("MissingPermission")
class CameraBluetooth(private val context: Context) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val mutex = Mutex()
    @Volatile private var pending: CompletableDeferred<ByteArray>? = null
    private var gatt: BluetoothGatt? = null
    @Volatile private var connected = false
    private var wokeCamera = false
    private var tryScreenOff = false
    private var device: BluetoothDevice? = null

    /** The camera had turned itself off by the time of the last [restartWifi]. */
    var wasAsleep = false
        private set

    /** Why the camera could not send photos with its screen off, or null if it did not have to be woken up. */
    var screenOffFailure: String? = null
        private set

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected = true
                pending?.complete(EMPTY)
            } else {
                connected = false
                pending?.completeExceptionally(IOException("Connexion Bluetooth perdue (code $status)"))
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = finish(status, EMPTY)

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) = finish(status, EMPTY)

        @Deprecated("Called before Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                finish(status, characteristic.value?.copyOf() ?: EMPTY)
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) = finish(status, value)
    }

    private fun finish(status: Int, value: ByteArray) {
        if (status == BluetoothGatt.GATT_SUCCESS) {
            pending?.complete(value)
        } else {
            pending?.completeExceptionally(IOException("Erreur Bluetooth (code $status)"))
        }
    }

    /** Emits nearby cameras until the collector stops. */
    private fun scan(): Flow<BluetoothDevice> = callbackFlow {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
            ?: throw IOException("Active le Bluetooth du téléphone")
        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val ricoh = record?.getManufacturerSpecificData(GrBluetooth.COMPANY_ID) != null
                val services = record?.serviceUuids.orEmpty().map { it.uuid }
                if (GrBluetooth.looksLikeCamera(ricoh, record?.deviceName, services)) trySend(result.device)
            }

            override fun onScanFailed(errorCode: Int) {
                close(IOException("Recherche Bluetooth impossible (code $errorCode)"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        awaitClose { if (adapter.isEnabled) scanner.stopScan(scanCallback) }
    }

    /**
     * Finds the camera, pairs and wakes it if needed, turns its Wi-Fi on and returns the network to join.
     * A powered-off camera is first asked for Wi-Fi without waking it, to spare its battery.
     */
    suspend fun startWifi(onStep: (String) -> Unit): WifiCredentials {
        wokeCamera = false
        tryScreenOff = true
        screenOffFailure = null
        onStep("Recherche de l'appareil…")
        val device = step(
            20_000,
            "Aucun appareil trouvé. Vérifie que son Bluetooth est activé et ferme Image Sync ou GR WORLD.",
        ) { scan().first() }

        this.device = device
        return openWithRetries(device, onStep)
    }

    /**
     * Same as [startWifi] with the camera already found. Android does not allow
     * scanning for it while the phone is locked.
     */
    suspend fun restartWifi(onStep: (String) -> Unit): WifiCredentials {
        close()
        wasAsleep = false
        tryScreenOff = screenOffFailure == null
        return openWithRetries(device ?: throw IOException("Appareil inconnu"), onStep)
    }

    private suspend fun openWithRetries(device: BluetoothDevice, onStep: (String) -> Unit): WifiCredentials {
        // A camera that is waking up drops its first link: connect again.
        repeat(MAX_ATTEMPTS - 1) { attempt ->
            try {
                return openWifi(device, onStep)
            } catch (e: PairingException) {
                throw e
            } catch (_: IOException) {
                close()
                delay(500L * (attempt + 1))
            }
        }
        return openWifi(device, onStep)
    }

    private suspend fun openWifi(device: BluetoothDevice, onStep: (String) -> Unit): WifiCredentials {
        onStep("Connexion Bluetooth…")
        perform(15_000) {
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            gatt != null
        }
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            onStep("Appairage : confirme le code si le téléphone le demande…")
            bond(device)
        }
        perform(15_000) { gatt?.discoverServices() == true }

        val mode = read(GrBluetooth.CAMERA_SERVICE, GrBluetooth.OPERATION_MODE).firstOrNull()
        if (mode == GrBluetooth.MODE_BLUETOOTH_ONLY) wasAsleep = true
        if (mode == GrBluetooth.MODE_BLUETOOTH_ONLY && !startWifiScreenOff(onStep)) {
            onStep("Réveil de l'appareil…")
            wokeCamera = true
            try {
                writeNetworkType(GrBluetooth.NETWORK_ACCESS_POINT)
            } catch (_: IOException) {
                // Often refused while off. Asked again below, once awake.
            }
            write(GrBluetooth.CAMERA_SERVICE, GrBluetooth.OPERATION_MODE, GrBluetooth.MODE_PLAYBACK)
            delay(4_000)
        }

        onStep("Activation du Wi-Fi de l'appareil…")
        var refusal: IOException? = null
        repeat(10) {
            try {
                if (readNetworkType() != GrBluetooth.NETWORK_ACCESS_POINT) {
                    writeNetworkType(GrBluetooth.NETWORK_ACCESS_POINT)
                }
                val ssid = readString(GrBluetooth.SSID)
                val passphrase = readString(GrBluetooth.PASSPHRASE)
                if (readNetworkType() == GrBluetooth.NETWORK_ACCESS_POINT &&
                    ssid.isNotEmpty() && passphrase.isNotEmpty()
                ) {
                    // Bluetooth and Wi-Fi share the 2.4 GHz band: leave it to the transfer.
                    gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_LOW_POWER)
                    return WifiCredentials(ssid, passphrase)
                }
            } catch (e: IOException) {
                if (!connected) throw e
                refusal = e
            }
            delay(500)
        }
        throw IOException("L'appareil n'a pas activé son Wi-Fi", refusal)
    }

    /** Returns false if the camera has to be woken up instead. */
    private suspend fun startWifiScreenOff(onStep: (String) -> Unit): Boolean {
        if (!tryScreenOff) return false
        tryScreenOff = false // A new link after a failure goes the usual way.
        onStep("Activation du Wi-Fi sans allumer l'écran…")
        screenOffFailure = "Le GR a dû être réveillé : liaison coupée pendant l'essai écran éteint"
        if (!acceptsWifi()) {
            val modeAccepted = try {
                write(GrBluetooth.CAMERA_SERVICE, GrBluetooth.OPERATION_MODE, GrBluetooth.MODE_POWER_OFF_TRANSFER)
                true
            } catch (e: IOException) {
                if (!connected) throw e
                false
            }
            if (!modeAccepted || !acceptsWifi()) {
                screenOffFailure = "Le GR a dû être réveillé : transfert écran éteint refusé"
                return false
            }
        }
        screenOffFailure = null
        return true
    }

    private suspend fun acceptsWifi(): Boolean {
        try {
            writeNetworkType(GrBluetooth.NETWORK_ACCESS_POINT)
            repeat(4) {
                delay(500)
                if (readNetworkType() == GrBluetooth.NETWORK_ACCESS_POINT) return true
            }
        } catch (e: IOException) {
            if (!connected) throw e
        }
        return false
    }

    /** Asks for Wi-Fi again if the camera has turned it off since. */
    suspend fun keepWifiOn() {
        if (!connected) return
        try {
            if (readNetworkType() != GrBluetooth.NETWORK_ACCESS_POINT) {
                writeNetworkType(GrBluetooth.NETWORK_ACCESS_POINT)
            }
        } catch (_: IOException) {
            // Joining the network will tell whether it is still up.
        }
    }

    /** Turns the camera's Wi-Fi off, and the camera too if this session woke it up. */
    suspend fun stopWifi(andCamera: Boolean = wokeCamera) {
        if (!connected) return
        if (wokeCamera) {
            try {
                return powerOff()
            } catch (_: IOException) {
                // Go on in two steps.
            }
        }
        try {
            writeNetworkType(GrBluetooth.NETWORK_OFF)
        } finally {
            if (andCamera) write(GrBluetooth.CAMERA_SERVICE, GrBluetooth.CAMERA_POWER, GrBluetooth.POWER_OFF)
            wokeCamera = false
        }
    }

    /**
     * Turns the camera off, Wi-Fi included. Throws if it is still on afterwards.
     *
     * Its Wi-Fi must not be turned off first: the camera would go back to shooting
     * and extend its lens, only to be turned off right after.
     */
    suspend fun powerOff() {
        if (!connected) throw IOException("Bluetooth déconnecté")
        write(GrBluetooth.CAMERA_SERVICE, GrBluetooth.CAMERA_POWER, GrBluetooth.POWER_OFF)
        val off = withTimeoutOrNull(6_000) {
            // A camera that turns off drops the link.
            while (connected && !readsAsOff()) delay(500)
            true
        }
        if (off == null) throw IOException("L'appareil ne s'est pas éteint")
        wokeCamera = false
        stopLeftoverWifi()
    }

    /** A camera that was never woken up reads as off, even with its Wi-Fi still running. */
    private suspend fun stopLeftoverWifi() {
        delay(2_000)
        if (!connected) return
        try {
            if (readNetworkType() != GrBluetooth.NETWORK_OFF) writeNetworkType(GrBluetooth.NETWORK_OFF)
        } catch (e: IOException) {
            if (connected) throw e
        }
    }

    private suspend fun readsAsOff(): Boolean =
        try {
            read(GrBluetooth.CAMERA_SERVICE, GrBluetooth.CAMERA_POWER).firstOrNull() == GrBluetooth.POWER_OFF
        } catch (_: IOException) {
            false
        }

    fun close() {
        connected = false
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    private suspend fun readNetworkType() = read(GrBluetooth.WLAN_SERVICE, GrBluetooth.NETWORK_TYPE).firstOrNull()

    private suspend fun writeNetworkType(value: Byte) =
        write(GrBluetooth.WLAN_SERVICE, GrBluetooth.NETWORK_TYPE, value)

    private suspend fun bond(device: BluetoothDevice) {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        val result = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                @Suppress("DEPRECATION")
                val changed = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (changed?.address != device.address) return
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDED -> result.complete(true)
                    BluetoothDevice.BOND_NONE -> result.complete(false)
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        try {
            if (device.bondState == BluetoothDevice.BOND_NONE && !device.createBond()) {
                throw PairingException("Appairage impossible")
            }
            if (device.bondState == BluetoothDevice.BOND_BONDED) return
            val paired = withTimeoutOrNull(60_000) { result.await() }
                ?: throw PairingException("Appairage sans réponse")
            if (!paired) throw PairingException("Appairage refusé")
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private suspend fun readString(characteristic: UUID) =
        GrBluetooth.decodeString(read(GrBluetooth.WLAN_SERVICE, characteristic))

    private suspend fun read(service: UUID, characteristic: UUID): ByteArray {
        val target = find(service, characteristic)
        return perform(10_000) { gatt?.readCharacteristic(target) == true }
    }

    private suspend fun write(service: UUID, characteristic: UUID, value: Byte) {
        val target = find(service, characteristic)
        val bytes = byteArrayOf(value)
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        perform(10_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt?.writeCharacteristic(target, bytes, type) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run {
                    target.writeType = type
                    target.value = bytes
                    gatt?.writeCharacteristic(target) == true
                }
            }
        }
    }

    private fun find(service: UUID, characteristic: UUID): BluetoothGattCharacteristic =
        gatt?.getService(service)?.getCharacteristic(characteristic)
            ?: throw IOException("Cet appareil ne propose pas la fonction Bluetooth attendue")

    /** Android allows a single GATT operation at a time. */
    private suspend fun perform(timeoutMs: Long, start: () -> Boolean): ByteArray = mutex.withLock {
        val operation = CompletableDeferred<ByteArray>()
        pending = operation
        try {
            if (!start()) throw IOException("Opération Bluetooth refusée")
            step(timeoutMs, "L'appareil ne répond pas en Bluetooth") { operation.await() }
        } finally {
            pending = null
        }
    }

    private suspend fun <T> step(timeoutMs: Long, message: String, block: suspend () -> T): T =
        try {
            withTimeout(timeoutMs) { block() }
        } catch (e: TimeoutCancellationException) {
            throw IOException(message, e)
        }

    private companion object {
        val EMPTY = ByteArray(0)
        const val MAX_ATTEMPTS = 4
    }
}
