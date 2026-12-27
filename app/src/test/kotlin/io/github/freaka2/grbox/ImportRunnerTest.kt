package io.github.freaka2.grbox

import io.github.freaka2.grbox.core.Photo
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ImportRunnerTest {
    private val photos = (1..50).map { Photo("100RICOH", "R%07d.JPG".format(it)) }
    private val saved = mutableListOf<Photo>()
    private var reachable = true

    private fun run(reconnect: () -> Boolean = { reachable = true; true }, before: (Photo) -> Unit): ImportResult {
        val runner = ImportRunner({ before(it); saved += it }, { reachable }, { reconnect() })
        return runBlocking { runner.run(photos) }
    }

    private fun drop(): Nothing {
        reachable = false
        throw IOException("dropped")
    }

    @Test fun `resumes at the interrupted photo`() {
        var drops = 0
        val result = run { if (it == photos[30] && drops++ < 2) drop() }
        assertEquals(ImportResult(done = 50, failed = 0, reconnections = 2), result)
        assertEquals(photos, saved)
    }

    @Test fun `stops when the camera does not come back`() {
        val result = run(reconnect = { false }) { if (it == photos[30]) drop() }
        assertEquals(ImportResult(done = 30, failed = 0, reconnections = 0, lost = true), result)
    }

    @Test fun `does not reconnect forever without progress`() {
        val result = run { if (it == photos[30]) drop() }
        assertEquals(ImportResult(done = 30, failed = 0, reconnections = 3, lost = true), result)
    }

    @Test fun `skips a file the camera cannot send`() {
        val result = run { if (it == photos[3]) throw IOException("bad file") }
        assertEquals(ImportResult(done = 49, failed = 1, reconnections = 0), result)
    }

    @Test fun `picks the new photos, JPEG only if asked`() {
        val (old, jpeg, raw, video) = listOf("R1.JPG", "R2.JPG", "R2.DNG", "R3.MOV").map { Photo("100RICOH", it) }
        val all = listOf(old, jpeg, raw, video)
        assertEquals(listOf(jpeg), newPhotos(all, setOf(old.path), jpegOnly = true))
        assertEquals(listOf(jpeg, raw, video), newPhotos(all, setOf(old.path), jpegOnly = false))
    }

    @Test fun `stops when the phone is full`() {
        val result = run { if (it == photos[3]) throw StorageException(IOException("ENOSPC")) }
        assertEquals(3, result.done)
        assertNotNull(result.error)
    }
}
