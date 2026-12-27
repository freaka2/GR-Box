package io.github.freaka2.grbox

import io.github.freaka2.grbox.core.Photo
import java.io.IOException

/** The phone, not the camera, is the problem: trying again would not help. */
class StorageException(cause: IOException) : IOException("Écriture impossible : stockage du téléphone plein ?", cause)

data class ImportResult(
    val done: Int,
    /** Files the camera could not send although it was still answering. */
    val failed: Int,
    val reconnections: Int,
    /** The camera is out of reach for good. */
    val lost: Boolean = false,
    val error: String? = null,
)

/** Imports photos one by one, and picks up where it stopped when the connection drops. */
class ImportRunner(
    private val fetch: suspend (Photo) -> Unit,
    private val isReachable: suspend () -> Boolean,
    private val reconnect: suspend () -> Boolean,
) {
    suspend fun run(photos: List<Photo>): ImportResult {
        var result = ImportResult(0, 0, 0)
        var dropsInARow = 0
        for (photo in photos) {
            var refusals = 0
            while (true) {
                try {
                    fetch(photo)
                    result = result.copy(done = result.done + 1)
                    dropsInARow = 0
                    break
                } catch (e: StorageException) {
                    return result.copy(error = e.message)
                } catch (_: IOException) {
                    if (isReachable()) {
                        if (++refusals < MAX_TRIES) continue
                        result = result.copy(failed = result.failed + 1)
                        break
                    }
                    if (++dropsInARow > MAX_TRIES || !reconnect()) return result.copy(lost = true)
                    result = result.copy(reconnections = result.reconnections + 1)
                }
            }
        }
        return result
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}
