package io.github.chenlongapps.modelatlas.ui.update

import io.github.chenlongapps.modelatlas.update.Device
import io.github.chenlongapps.modelatlas.update.updateTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class DebugUpdateTest {
    @Test fun inspectionKeepsDeviceConstraintsAndAcceptsAnyPositiveReleaseCode() {
        val installed = Device("app.debug", 8, 33, listOf("arm64-v8a"), "2.0.0-debug")
        assertEquals(installed.copy(packageName = "app"), installed.updateTarget())
        assertEquals(installed.copy(packageName = "app", code = 0), installed.releaseBaseline())
    }
}
