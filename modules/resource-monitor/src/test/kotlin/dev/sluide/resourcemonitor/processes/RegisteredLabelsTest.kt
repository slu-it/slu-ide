package dev.sluide.resourcemonitor.processes

import dev.sluide.childprocesses.ChildProcessLabels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RegisteredLabelsTest {
    @Test
    fun `a registered process gets its label and folder, another pid none`() {
        // A pid no real process of the test JVM has, since the registry is app-wide.
        val pid = 987_654_321L
        ChildProcessLabels.register(FakeHandle(pid, calls = mutableListOf()), "Terminal 1", "app").use {
            assertEquals(ProcessLabel("Terminal 1", "app"), registeredLabelOf(pid, START))
            assertNull(registeredLabelOf(pid + 1, START))
        }
    }
}
