package io.github.freaka2.grbox

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

data class ImportProgress(val done: Int, val total: Int, val bytes: Long, val megabytesPerSecond: Double)

data class UiState(
    /** What the app is waiting for, or null when idle. */
    val step: String? = null,
    val message: String? = null,
    val camera: CameraProps? = null,
    /** Newest first. */
    val photos: List<Photo> = emptyList(),
    val imported: Set<String> = emptySet(),
    val progress: ImportProgress? = null,
    /** An import is running, or the camera is being turned off after one. */
    val working: Boolean = false,
)

/**
 * The connection to the camera. It belongs to the app, not to a screen, so that an
 * import goes on while the phone is locked or the app is closed.
 */
class CameraSession(private val application: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private val bluetooth = CameraBluetooth(application)
    private val wifi = CameraWifi(application) {
        scope.launch {
            // Expected when we are the ones disconnecting.
            if (client != null) disconnect("Connexion à l'appareil perdue")
        }
    }
    private val gallery = Gallery(application)
    private val thumbnails = LruCache<String, Bitmap>(300)
    private val thumbnailRequests = Semaphore(2)
    private var client: CameraClient? = null
    private var job: Job? = null
    private var disconnecting = false
    private var screenOpen = false

    fun onScreenOpened() {
        screenOpen = true
    }

    /** Leaves the camera alone once the app is closed, after the current import if there is one. */
    fun onScreenClosed() {
        screenOpen = false
        if (!_state.value.working && client != null) disconnect()
    }

    fun connectWithBluetooth(screenOff: Boolean) =
        connect { bluetooth.startWifi(screenOff, ::showStep) }

    fun connectManually(ssid: String, passphrase: String) =
        connect { WifiCredentials(ssid.trim(), passphrase.trim()) }

    private fun connect(credentials: suspend () -> WifiCredentials) {
        if (disconnecting || job?.isActive == true) return
        job = scope.launch {
            _state.value = UiState(step = "Connexion…")
            try {
                val target = credentials()
                showStep("Connexion au Wi-Fi ${target.ssid}…")
                val network = try {
                    wifi.connect(target)
                } catch (_: IOException) {
                    // The first attempt can fail when the camera has only just woken up.
                    showStep("Nouvel essai de connexion au Wi-Fi ${target.ssid}…")
                    bluetooth.keepWifiOn()
                    delay(2_000)
                    wifi.connect(target)
                }
                val camera = CameraClient { network.openConnection(it) as HttpURLConnection }
                showStep("Lecture de la liste des photos…")
                val loaded = withContext(Dispatchers.IO) {
                    UiState(
                        camera = camera.props(),
                        photos = camera.photos().asReversed(),
                        imported = gallery.importedPaths(),
                        message = bluetooth.screenOffResult,
                    )
                }
                client = camera
                _state.value = loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                release()
                val reason = e.message ?: "Connexion impossible"
                _state.value = UiState(message = listOfNotNull(reason, bluetooth.screenOffResult).joinToString("\n"))
            }
        }
    }

    /** With [powerOff], turns the camera off once every photo has been imported. */
    fun import(photos: List<Photo>, powerOff: Boolean) {
        val camera = client ?: return
        if (photos.isEmpty() || disconnecting || job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(message = null, working = true) }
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
            TransferService.start(application)
            var error: String? = null
            wifi.setFullSpeed(true)
            try {
                // Oldest first, so that the gallery keeps the shooting order.
                for (photo in photos.asReversed()) {
                    withContext(Dispatchers.IO) {
                        var lastUpdate = 0L
                        gallery.save(photo) { out ->
                            bytes += camera.download(photo, out) { current ->
                                ensureActive()
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastUpdate > 250) {
                                    lastUpdate = now
                                    publish(current)
                                }
                            }
                        }
                    }
                    done++
                    _state.update { it.copy(imported = it.imported + photo.path) }
                    publish(0)
                }
            } catch (e: IOException) {
                error = e.message ?: "Transfert interrompu"
            } finally {
                wifi.setFullSpeed(false)
                val last = _state.value.progress
                val link = wifi.describeLink()
                // Stay at work until the camera has been dealt with.
                val notDone = powerOff && done == photos.size || !screenOpen
                _state.update { state ->
                    val summary = "$done sur ${photos.size} importées" +
                        (last?.let { " (%.1f Mo/s)".format(it.megabytesPerSecond) } ?: "")
                    state.copy(progress = null, working = notDone, message = listOfNotNull(error, summary, link).joinToString("\n"))
                }
            }
            val complete = done == photos.size
            if (powerOff && !complete) {
                _state.update { it.copy(message = "${it.message}\nLe GR n'a pas été éteint.") }
            }
            if (powerOff && complete) {
                disconnect(_state.value.message, powerOff = true)
            } else if (!screenOpen) {
                disconnect(_state.value.message)
            }
        }
    }

    fun cancelImport() {
        if (_state.value.progress != null) job?.cancel()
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
                    val result = if (off) "GR éteint." else "Le GR n'a pas confirmé son extinction : vérifie-le."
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
