package io.github.freaka2.grbox.core

import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class CameraProps(
    val errCode: Int = 200,
    val errMsg: String = "",
    val model: String? = null,
    val firmwareVersion: String? = null,
    val battery: Int? = null,
    /** Address of the camera's Wi-Fi. */
    val macAddress: String? = null,
)

@Serializable
private data class PhotoListResponse(
    val errCode: Int = 200,
    val errMsg: String = "",
    val dirs: List<Directory> = emptyList(),
) {
    @Serializable
    data class Directory(val name: String, val files: List<String> = emptyList())
}

/**
 * Blocking client for the HTTP API the camera serves on its own Wi-Fi network.
 *
 * [open] lets Android route the requests through the camera's network while the
 * phone keeps using mobile data for everything else.
 */
class CameraClient(
    private val baseUrl: String = "http://192.168.0.1/v1",
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun props(): CameraProps =
        getJson("props", CameraProps.serializer()).also { checkCode(it.errCode, it.errMsg) }

    /** Importable files, in the camera's order (oldest first). */
    fun photos(): List<Photo> {
        val all = LinkedHashSet<Photo>()
        var after: Photo? = null
        while (true) {
            val query = after?.let { "?after=${it.path}" }.orEmpty()
            val response = getJson("photos$query", PhotoListResponse.serializer())
            checkCode(response.errCode, response.errMsg)
            val page = response.dirs.flatMap { dir -> dir.files.map { Photo(dir.name, it) } }
            val grew = all.addAll(page)
            after = page.lastOrNull()?.takeIf { Photo.isSafeName(it.folder) && Photo.isSafeName(it.file) }
            if (page.size < PAGE_SIZE || !grew || after == null) break
        }
        return all.filter { Photo.isSafeName(it.folder) && Photo.isSafeName(it.file) && it.kind != null }
    }

    fun thumbnail(photo: Photo): ByteArray =
        request("photos/${photo.path}?size=thumb") { it.inputStream.readBytes() }

    /**
     * Copies the original file to [out] and returns its size.
     * Throws if the camera drops the connection before the end of the file.
     */
    fun download(photo: Photo, out: OutputStream, onBytes: (Long) -> Unit = {}): Long =
        request("photos/${photo.path}") { connection ->
            val expected = connection.contentLengthLong
            var total = 0L
            connection.inputStream.use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    total += count
                    onBytes(total)
                }
            }
            if (total == 0L || expected >= 0 && total != expected) {
                throw IOException("Fichier incomplet : ${photo.path} ($total octets sur $expected)")
            }
            total
        }

    /** Turns the camera off. */
    fun powerOff() = request("device/finish", body = "{}") { it.inputStream.readBytes() }

    private fun <T> getJson(path: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        val body = request(path) { it.inputStream.readBytes().toString(Charsets.UTF_8) }
        return try {
            json.decodeFromString(serializer, body)
        } catch (e: SerializationException) {
            throw IOException("Réponse inattendue de l'appareil ($path)", e)
        }
    }

    private fun <T> request(path: String, body: String? = null, read: (HttpURLConnection) -> T): T {
        val connection = open(URL("$baseUrl/$path"))
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("L'appareil a répondu $status ($path)")
            // Once read to the end, the connection is reused for the next request.
            return read(connection)
        } catch (e: Throwable) {
            connection.disconnect()
            throw e
        }
    }

    private fun checkCode(code: Int, message: String) {
        if (code != 200) throw IOException("Erreur de l'appareil $code : $message")
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
        const val PAGE_SIZE = 3000 // The camera never lists more files at once.
        const val BUFFER_SIZE = 64 * 1024
    }
}
