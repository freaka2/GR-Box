package io.github.freaka2.grbox

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WifiJoinTest {
    private val tried = mutableListOf<String?>()
    private var pauses = 0

    private fun join(address: String?, failures: Int) = runBlocking {
        joinWifi(address, { pauses++ }) {
            tried += it
            if (tried.size <= failures) throw IOException("refused")
            "network"
        }
    }

    @Test fun `uses the known address first`() {
        assertEquals(Joined("network", true), join(ADDRESS, failures = 0))
        assertEquals(listOf<String?>(ADDRESS), tried)
    }

    @Test fun `does without an address that fails`() {
        assertEquals(Joined("network", false), join(ADDRESS, failures = 1))
        assertEquals(listOf(ADDRESS, null), tried)
    }

    @Test fun `tries twice without an address`() {
        assertEquals(Joined("network", null), join(null, failures = 1))
        assertEquals(1, pauses)
    }

    @Test fun `gives up in the end`() {
        assertThrows(IOException::class.java) { join(ADDRESS, failures = 9) }
        assertEquals(listOf(ADDRESS, null, null), tried)
        assertEquals(2, pauses)
    }

    private companion object {
        const val ADDRESS = "02:00:00:12:34:56"
    }
}
