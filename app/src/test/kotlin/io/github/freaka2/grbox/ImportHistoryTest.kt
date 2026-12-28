package io.github.freaka2.grbox

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ImportHistoryTest {
    // A new instance each time, as after a restart of the app.
    private val history get() = ImportHistory(RuntimeEnvironment.getApplication())

    @Test fun `keeps photos deleted from the phone`() {
        history.add(CameraType.GR, "a")
        history.add(CameraType.GR, "b")
        assertEquals(setOf("a", "b"), history.update(CameraType.GR, onCard = setOf("a", "b", "c"), onPhone = setOf("a")))
    }

    @Test fun `learns from photos imported by earlier versions`() {
        history.update(CameraType.GR, onCard = setOf("a", "b"), onPhone = setOf("a"))
        assertEquals(setOf("a"), history.update(CameraType.GR, onCard = setOf("a", "b"), onPhone = emptySet()))
    }

    @Test fun `forgets photos that left the card`() {
        history.add(CameraType.GR, "a")
        history.update(CameraType.GR, onCard = emptySet(), onPhone = emptySet())
        assertEquals(emptySet<String>(), history.update(CameraType.GR, onCard = setOf("a"), onPhone = emptySet()))
    }

    @Test fun `keeps cameras apart`() {
        history.add(CameraType.GR, "a")
        history.update(CameraType.KF, onCard = emptySet(), onPhone = emptySet())
        assertEquals(setOf("a"), history.update(CameraType.GR, onCard = setOf("a"), onPhone = emptySet()))
    }
}
