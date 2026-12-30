package dev.sluide.osnotifications

import dev.sluide.testsupport.LogCapture
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals

class GuardedTest {
    @Test
    fun `what a native callback throws is logged by its class and goes no further`() {
        var ran = false
        LogCapture(UserNotifications::class.java.name).use { log ->
            guarded {
                ran = true
                throw StackOverflowError("secret detail")
            }

            assertEquals(
                listOf(Level.WARNING to "A notification callback failed: java.lang.StackOverflowError"),
                log.lines.toList(),
            )
        }
        assertEquals(true, ran)
    }
}
