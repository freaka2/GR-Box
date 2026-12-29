package io.github.freaka2.grbox

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Network
import android.os.SystemClock
import android.util.LruCache
import io.github.freaka2.grbox.core.CameraClient
import io.github.freaka2.grbox.core.CameraProps
import io.github.freaka2.grbox.core.Photo
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ImportProgress(
    val done: Int,
    val total: Int,
    val bytes: Long,
    val megabytesPerSecond: Double,
    val reconnecting: Boolean = false,
)

data class UiState(
    /** What the app is waiting for, or null when idle. */
    val step: String? = null,
    val message: String? = null,
    val camera: CameraProps? = null,
    /** Newest first. */
    val photos: List<Photo> = emptyList(),
    val imported: Set<String> = emptySet(),
    val progress: ImportProgress? = null,
    /** The phone may be locked: an import is running, or being prepared or wrapped up. */
    val working: Boolean = false,
    /** The phone's current Wi-Fi may be what prevents joining the camera. */
    val offerWifiSettings: Boolean = false,
)

private val MAC_ADDRESS = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

/**
 * The connection to the camera. It belongs to the app, not to a screen, so that an
 * import goes on while the phone is locked or the app is closed.
 */
class CameraSession(private val application: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    val settings = CameraSettings(application)
    private val _type = MutableStateFlow(settings.type)
    val type = _type.asStateFlow()
    private val cameraName get() = "Le ${_type.value.shortName}"

    private val bluetooth = CameraBluetooth(application)
    private val wifi = CameraWifi(application) {
        scope.launch {
            // Expected when we are the ones disconnecting.
            // An import reconnects by itself.
            if (client != null && !_state.value.working) disconnect("Connexion à l'appareil perdue")
        }
    }
    private val gallery = Gallery(application)
    private val history = ImportHistory(application)
    private val thumbnails = LruCache<String, Bitmap>(300)
    private val thumbnailRequests = Semaphore(2)
    private var client: CameraClient? = null
    private var job: Job? = null
    private var disconnecting = false

    /** Null when the camera gives its network over Bluetooth. */
    private var manualCredentials: WifiCredentials? = null
    private var screenOpen = false

    fun onScreenOpened() {
        screenOpen = true
    }

    /** Leaves the camera alone once the app is closed, after the current import if there is one. */
    fun onScreenClosed() {
        screenOpen = false
        if (!_state.value.working && client != null) disconnect()
    }

    fun selectType(type: CameraType) {
        if (job?.isActive == true || disconnecting) return
        settings.type = type
        _type.value = type
        _state.update { it.copy(message = null) }
    }

    fun connectWithBluetooth() =
        connect {
            manualCredentials = null
            bluetooth.startWifi(::showStep)
        }

    fun connectManually(ssid: String, passphrase: String) =
        connect { WifiCredentials(ssid.trim(), passphrase.trim()).also { manualCredentials = it } }

    /** Connects, imports what is new and turns the camera off, with nothing else to press. */
    fun importNewAndPowerOff(jpegOnly: Boolean) {
        if (disconnecting || job?.isActive == true) return
        job = scope.launch {
            _state.value = UiState(step = "Connexion…", working = true)
            // Now rather than with the import: Android wants the app to be on screen.
            TransferService.start(application)
            manualCredentials = null
            if (!open { bluetooth.startWifi(::showStep) }) return@launch
            val photos = newPhotos(_state.value.photos, _state.value.imported, jpegOnly)
            if (photos.isEmpty()) {
                val what = if (jpegOnly) "Aucun nouveau JPEG." else "Aucune nouvelle photo."
                disconnect(listOfNotNull(what, _state.value.message).joinToString("\n"), powerOff = true)
            } else {
                // Nobody is watching: what could not be imported stays on the card for next time.
                transfer(photos, powerOff = true, evenIfIncomplete = true)
            }
        }
    }

    private fun connect(credentials: suspend () -> WifiCredentials) {
        if (disconnecting || job?.isActive == true) return
        job = scope.launch {
            _state.value = UiState(step = "Connexion…")
            open(credentials)
        }
    }

    private suspend fun open(credentials: suspend () -> WifiCredentials): Boolean {
        // Set while joining the camera: the likely culprit if that fails.
        var otherWifi = false
        try {
            val target = credentials()
            otherWifi = wifi.isOnAnotherNetwork()
            showStep("Connexion au Wi-Fi ${target.ssid}…")
            val network = join(target) { showStep("Nouvel essai de connexion au Wi-Fi ${target.ssid}…") }
            otherWifi = false
            val camera = openClient(network)
            showStep("Lecture de la liste des photos…")
            val loaded = withContext(Dispatchers.IO) {
                val photos = camera.photos().asReversed()
                UiState(
                    camera = camera.props(),
                    photos = photos,
                    imported = history.update(_type.value, photos.mapTo(HashSet()) { it.path }, gallery.importedPaths()),
                    message = bluetooth.screenOffFailure.takeIf { manualCredentials == null },
                    working = _state.value.working,
                )
            }
            client = camera
            manualCredentials?.let { settings.remember(_type.value, it) }
            loaded.camera?.macAddress?.takeIf(MAC_ADDRESS::matches)?.let { settings.rememberAddress(target.ssid, it) }
            _state.value = loaded
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_state.value.working) {
                // Nobody is watching: do not leave on a camera that was woken up for this.
                try {
                    bluetooth.stopWifi()
                } catch (_: IOException) {
                    // Out of reach.
                }
            }
            release()
            val reason = e.message ?: "Connexion impossible"
            val lines = listOfNotNull(
                reason,
                "Ton téléphone est déjà sur un autre Wi-Fi : déconnecte-le, puis réessaie.".takeIf { otherWifi },
                bluetooth.screenOffFailure.takeIf { manualCredentials == null },
            )
            _state.value = UiState(message = lines.joinToString("\n"), offerWifiSettings = otherWifi)
            return false
        }
    }

    /** With [powerOff], turns the camera off once every photo has been imported. */
    fun import(photos: List<Photo>, powerOff: Boolean) {
        if (client == null || photos.isEmpty() || disconnecting || job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(message = null, working = true) }
            TransferService.start(application)
            transfer(photos, powerOff)
        }
    }

    private suspend fun transfer(photos: List<Photo>, powerOff: Boolean, evenIfIncomplete: Boolean = false) {
        val start = SystemClock.elapsedRealtime()
        var bytes = 0L
        var done = 0
        fun publish(current: Long) {
            val seconds = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1) / 1000.0
            val total = bytes + current
            _state.update {
                it.copy(progress = ImportProgress(done, photos.size, total, total / 1_000_000.0 / seconds))
            }
        }
        publish(0)
        wifi.setFullSpeed(true)
        var result = ImportResult(0, 0, 0)
        var asleep = 0
        var ended = false
        try {
            val runner = ImportRunner(
                fetch = { photo ->
                    val current = client ?: throw IOException("Déconnecté")
                    withContext(Dispatchers.IO) {
                        var lastUpdate = 0L
                        gallery.save(photo) { out ->
                            bytes += current.download(photo, out) { received ->
                                ensureActive()
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastUpdate > 250) {
                                    lastUpdate = now
                                    publish(received)
                                }
                            }
                        }
                    }
                    done++
                    history.add(_type.value, photo.path)
                    _state.update { it.copy(imported = it.imported + photo.path) }
                    publish(0)
                },
                isReachable = ::isReachable,
                reconnect = {
                    _state.update { it.copy(progress = it.progress?.copy(reconnecting = true)) }
                    reconnect().also {
                        if (bluetooth.wasAsleep) asleep++
                        publish(0)
                    }
                },
            )
            // Oldest first, so that the gallery keeps the shooting order.
            result = runner.run(photos.asReversed())
            ended = true
        } finally {
            wifi.setFullSpeed(false)
            val last = _state.value.progress
            val lines = listOfNotNull(
                result.error,
                "$done sur ${photos.size} importées" +
                    (last?.let { " (%.1f Mo/s)".format(it.megabytesPerSecond) } ?: ""),
                "Refusées par l'appareil : ${result.failed}".takeIf { result.failed > 0 },
                "Coupures rattrapées : ${result.reconnections}".takeIf { result.reconnections > 0 },
                "$cameraName s'était éteint tout seul : $asleep fois".takeIf { asleep > 0 },
                "Connexion perdue. Reconnecte-toi : l'import reprendra avec les photos restantes."
                    .takeIf { result.lost },
                bluetooth.screenOffFailure.takeIf { manualCredentials == null },
                wifi.describeLink(),
            )
            // Stay at work until the camera has been dealt with.
            val closing = ended && powerOff && (evenIfIncomplete || done == photos.size) || result.lost || !screenOpen
            _state.update { it.copy(progress = null, working = closing, message = lines.joinToString("\n")) }
        }
        val turnOff = powerOff && !result.lost && (evenIfIncomplete || done == photos.size)
        if (powerOff && !turnOff) {
            _state.update { it.copy(message = "${it.message}\n$cameraName n'a pas été éteint.") }
        }
        if (turnOff) {
            disconnect(_state.value.message, powerOff = true)
        } else if (result.lost || !screenOpen) {
            disconnect(_state.value.message)
        }
    }

    private suspend fun join(target: WifiCredentials, onRetry: () -> Unit): Network {
        val joined = joinWifi(
            address = settings.address(target.ssid),
            beforeRetry = {
                onRetry()
                bluetooth.keepWifiOn()
                delay(2_000)
            },
        ) { address -> wifi.connect(target, address) }
        joined.addressWorked?.let { settings.noteAddress(target.ssid, it) }
        return joined.network
    }

    private suspend fun isReachable(): Boolean {
        val camera = client ?: return false
        return try {
            withContext(Dispatchers.IO) { camera.props() }
            true
        } catch (_: IOException) {
            false
        }
    }

    /** Brings the connection back during an import, waking the camera up if it has turned itself off. */
    private suspend fun reconnect(): Boolean {
        val credentials = manualCredentials
        for (pause in listOf(1_000L, 5_000L, 15_000L)) {
            delay(pause)
            try {
                val target = credentials ?: bluetooth.restartWifi {}
                client = openClient(join(target) {})
                if (isReachable()) return true
            } catch (_: IOException) {
                // Try again after a longer pause.
            }
        }
        return false
    }

    private fun openClient(network: Network) = CameraClient { network.openConnection(it) as HttpURLConnection }

    fun cancelImport() {
        val progress = _state.value.progress ?: return
        if (progress.reconnecting) disconnect("Import arrêté : ${progress.done} sur ${progress.total}") else job?.cancel()
    }

    suspend fun thumbnail(photo: Photo): Bitmap? {
        thumbnails.get(photo.path)?.let { return it }
        val camera = client ?: return null
        return thumbnailRequests.withPermit {
            // The camera is slow: an import gets it all.
            state.first { it.progress == null }
            withContext(Dispatchers.IO) {
                try {
                    val data = camera.thumbnail(photo)
                    BitmapFactory.decodeByteArray(data, 0, data.size)?.also { thumbnails.put(photo.path, it) }
                } catch (_: IOException) {
                    null
                }
            }
        }
    }

    fun disconnect(message: String? = null, powerOff: Boolean = false) {
        if (disconnecting) return
        disconnecting = true
        val current = job
        scope.launch {
            // The import itself may be the caller, about to end.
            current?.cancel()
            current?.join()
            val camera = client
            client = null
            thumbnails.evictAll()
            _state.value = UiState(message = message, working = _state.value.working)
            try {
                if (powerOff) {
                    val off = powerOff(camera)
                    val result = if (off) "$cameraName est éteint." else "$cameraName n'a pas confirmé son extinction : vérifie-le."
                    _state.update { it.copy(message = listOfNotNull(message, result).joinToString("\n")) }
                } else {
                    bluetooth.stopWifi()
                }
            } catch (_: IOException) {
                // The camera may already be off.
            } finally {
                release()
                disconnecting = false
                _state.update { it.copy(working = false) }
            }
        }
    }

    /** Bluetooth first, then Wi-Fi when there is no Bluetooth link. */
    private suspend fun powerOff(camera: CameraClient?): Boolean {
        try {
            bluetooth.powerOff()
            return true
        } catch (_: IOException) {
            if (camera == null) return false
        }
        return try {
            withContext(Dispatchers.IO) { camera.powerOff() }
            true
        } catch (_: IOException) {
            try {
                bluetooth.stopWifi(andCamera = true)
            } catch (_: IOException) {
                // The user is told to check the camera.
            }
            false
        }
    }

    fun showMessage(message: String) = _state.update { it.copy(message = message) }

    private fun showStep(step: String) = _state.update { it.copy(step = step) }

    private fun release() {
        wifi.disconnect()
        bluetooth.close()
    }
}
