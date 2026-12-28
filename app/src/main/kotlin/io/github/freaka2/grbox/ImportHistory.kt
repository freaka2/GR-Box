package io.github.freaka2.grbox

import android.content.Context
import androidx.core.content.edit

/** Remembers what was imported, so that photos deleted from the phone do not come back. */
class ImportHistory(context: Context) {
    private val preferences = context.getSharedPreferences("imports", Context.MODE_PRIVATE)

    /**
     * Returns the paths [onCard] that were already imported, whether or not they are still [onPhone].
     *
     * Forgets the others: once the card is formatted, the camera may use the same names for new photos.
     */
    fun update(type: CameraType, onCard: Set<String>, onPhone: Set<String>): Set<String> {
        val known = read(type)
        val imported = onCard.filterTo(HashSet()) { it in onPhone || it in known }
        write(type, imported)
        return imported
    }

    fun add(type: CameraType, path: String) = write(type, read(type) + path)

    private fun read(type: CameraType): Set<String> = preferences.getStringSet(type.name, null).orEmpty()

    private fun write(type: CameraType, paths: Set<String>) = preferences.edit { putStringSet(type.name, paths) }
}
