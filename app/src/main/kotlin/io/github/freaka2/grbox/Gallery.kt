package io.github.freaka2.grbox

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import io.github.freaka2.grbox.core.Photo
import io.github.freaka2.grbox.core.PhotoKind
import java.io.IOException
import java.io.OutputStream

/** Stores imports in the phone's gallery: Pictures/GR-Box, or Movies/GR-Box for videos. */
class Gallery(context: Context) {
    private val resolver = context.contentResolver

    /** Paths, as on the camera, of the files this app already imported. */
    fun importedPaths(): Set<String> =
        COLLECTIONS.flatMap { (collection, root) ->
            val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME)
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            resolver.query(collection, columns, selection, arrayOf("$root/%"), null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(cursor.getString(0).removePrefix("$root/") + cursor.getString(1))
                    }
                }
            }.orEmpty()
        }.toSet()

    /** The file only shows up in the gallery once [write] has succeeded. */
    fun save(photo: Photo, write: (OutputStream) -> Unit) {
        val kind = requireNotNull(photo.kind)
        val (collection, root) = if (kind == PhotoKind.VIDEO) VIDEOS else IMAGES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, photo.file)
            put(MediaStore.MediaColumns.MIME_TYPE, kind.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$root/${photo.folder}/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw StorageException(IOException("MediaStore"))
        try {
            val out = resolver.openOutputStream(uri) ?: throw StorageException(IOException("MediaStore"))
            StorageStream(out).use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Tells writing errors apart from the camera's reading errors. */
    private class StorageStream(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = guard { out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = guard { out.write(b, off, len) }
        override fun flush() = guard { out.flush() }
        override fun close() = guard { out.close() }

        private inline fun guard(block: () -> Unit) =
            try {
                block()
            } catch (e: IOException) {
                throw StorageException(e)
            }
    }

    private companion object {
        val IMAGES: Pair<Uri, String> =
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Pictures/GR-Box"
        val VIDEOS: Pair<Uri, String> =
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/GR-Box"
        val COLLECTIONS = listOf(IMAGES, VIDEOS)
    }
}
