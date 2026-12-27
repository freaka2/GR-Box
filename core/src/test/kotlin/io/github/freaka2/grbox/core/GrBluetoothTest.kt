package io.github.freaka2.grbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrBluetoothTest {
    @Test fun `strips padding from strings`() {
        assertEquals("GR_123ABC", GrBluetooth.decodeString("GR_123ABC\u0000\u0000".toByteArray()))
    }

    @Test fun `recognises cameras by manufacturer, name or service`() {
        assertTrue(GrBluetooth.looksLikeCamera(true, null, emptyList()))
        assertTrue(GrBluetooth.looksLikeCamera(false, "GR_123ABC", emptyList()))
        assertTrue(GrBluetooth.looksLikeCamera(false, "RICOH GR IIIx", emptyList()))
        assertTrue(GrBluetooth.looksLikeCamera(false, null, listOf(GrBluetooth.BLUETOOTH_CONTROL_SERVICE)))
        assertFalse(GrBluetooth.looksLikeCamera(false, "Casque", emptyList()))
        assertFalse(GrBluetooth.looksLikeCamera(false, null, listOf(GrBluetooth.CAMERA_SERVICE)))
    }
}
