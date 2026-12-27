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

data class WifiCredentials(val ssid: String, val passphrase: String)

/** One GATT session with the camera. The UI must hold the Bluetooth permissions before using it. */
@SuppressLint("MissingPermission")
class CameraBluetooth(private val context: Context) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val mutex = Mutex()
    @Volatile private var pending: CompletableDeferred<ByteArray>? = null
    private var gatt: BluetoothGatt? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                pending?.complete(EMPTY)
            } else {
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
                if (GrBluetooth.looksLikeCamera(ricoh, record?.deviceName)) trySend(result.device)
            }

            override fun onScanFailed(errorCode: Int) {
                close(IOException("Recherche Bluetooth impossible (code $errorCode)"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        awaitClose { if (adapter.isEnabled) scanner.stopScan(scanCallback) }
    }

    /** Finds the camera, pairs if needed, turns its Wi-Fi on and returns the network to join. */
    suspend fun startWifi(onStep: (String) -> Unit): WifiCredentials {
        onStep("Recherche de l'appareil…")
        val device = step(20_000, "Aucun appareil trouvé. Vérifie que son Bluetooth est activé.") { scan().first() }

        onStep("Connexion Bluetooth…")
        perform(15_000) {
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            gatt != null
        }

        onStep("Appairage : confirme le code si le téléphone le demande…")
        bond(device)
        perform(15_000) { gatt?.discoverServices() == true }

        onStep("Activation du Wi-Fi de l'appareil…")
        write(GrBluetooth.WLAN_SERVICE, GrBluetooth.NETWORK_TYPE, GrBluetooth.NETWORK_ACCESS_POINT)
        repeat(10) {
            val ssid = readString(GrBluetooth.SSID)
            val passphrase = readString(GrBluetooth.PASSPHRASE)
            val on = read(GrBluetooth.WLAN_SERVICE, GrBluetooth.NETWORK_TYPE).firstOrNull() ==
                GrBluetooth.NETWORK_ACCESS_POINT
            if (on && ssid.isNotEmpty() && passphrase.isNotEmpty()) return WifiCredentials(ssid, passphrase)
            delay(500)
        }
        throw IOException("L'appareil n'a pas activé son Wi-Fi")
    }

    suspend fun stopWifi() {
        if (gatt != null) write(GrBluetooth.WLAN_SERVICE, GrBluetooth.NETWORK_TYPE, GrBluetooth.NETWORK_OFF)
    }

    fun close() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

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
                throw IOException("Appairage impossible")
            }
            if (device.bondState == BluetoothDevice.BOND_BONDED) return
            if (!step(60_000, "Appairage sans réponse") { result.await() }) throw IOException("Appairage refusé")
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
    }
}
