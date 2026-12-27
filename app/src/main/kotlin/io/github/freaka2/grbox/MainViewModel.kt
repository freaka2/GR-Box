package io.github.freaka2.grbox

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.freaka2.grbox.core.CameraClient
import io.github.freaka2.grbox.core.CameraProps
import io.github.freaka2.grbox.core.Photo
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private val bluetooth = CameraBluetooth(application)
    private val wifi = CameraWifi(application) { disconnect("Connexion à l'appareil perdue") }
    private val gallery = Gallery(application)
    private val thumbnails = LruCache<String, Bitmap>(300)
    private val thumbnailRequests = Semaphore(2)
    private var client: CameraClient? = null
    private var job: Job? = null

    fun connectWithBluetooth() = connect { bluetooth.startWifi(::showStep) }

    fun connectManually(ssid: String, passphrase: String) =
        connect { WifiCredentials(ssid.trim(), passphrase.trim()) }

    private fun connect(credentials: suspend () -> WifiCredentials) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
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
                    )
                }
                client = camera
                _state.value = loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                release()
                _state.value = UiState(message = e.message ?: "Connexion impossible")
            }
        }
    }

    fun import(photos: List<Photo>) {
        val camera = client ?: return
        if (photos.isEmpty() || job?.isActive == true) return
        job = viewModelScope.launch {
            _state.update { it.copy(message = null) }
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
                _state.update { state ->
                    val summary = "$done sur ${photos.size} importées" +
                        (last?.let { " (%.1f Mo/s)".format(it.megabytesPerSecond) } ?: "")
                    state.copy(progress = null, message = listOfNotNull(error, summary, link).joinToString("\n"))
                }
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

    fun disconnect(message: String? = null) {
        viewModelScope.launch {
            job?.cancel()
            job?.join()
            client = null
            thumbnails.evictAll()
            _state.value = UiState(message = message)
            try {
                bluetooth.stopWifi()
            } catch (_: IOException) {
                // The camera may already be off.
            } finally {
                release()
            }
        }
    }

    fun showMessage(message: String) = _state.update { it.copy(message = message) }

    private fun showStep(step: String) = _state.update { it.copy(step = step) }

    private fun release() {
        wifi.disconnect()
        bluetooth.close()
    }

    override fun onCleared() = release()
}
