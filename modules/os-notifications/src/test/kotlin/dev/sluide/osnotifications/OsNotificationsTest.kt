package dev.sluide.osnotifications

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class OsNotificationsTest {
    /** Records what it was asked. */
    private class FakeBackend : NotificationBackend {
        val sent = mutableListOf<Triple<String, String, () -> Unit>>()
        var closed = 0

        override fun send(
            title: String,
            message: String,
            onClick: () -> Unit,
        ) {
            sent += Triple(title, message, onClick)
        }

        override fun close() {
            closed++
        }
    }

    @ParameterizedTest
    @CsvSource(
        "Mac OS X, MacNotificationCenter",
        "Linux, NotifySendBackend",
        "Windows 11, NoNotifications",
        "FreeBSD, NoNotifications",
        "'', NoNotifications",
    )
    fun `the backend of the system`(
        osName: String,
        backend: String,
    ) {
        assertEquals(backend, NotificationBackends.forPlatform(osName)::class.simpleName)
    }

    @Test
    fun `the app's notifications use the backend of the running system`() {
        assertEquals(NotificationBackends.forPlatform()::class, OsNotifications().backend::class)
    }

    @Test
    fun `a notification goes to the backend with its click`() {
        val backend = FakeBackend()
        val onClick = {}

        OsNotifications(backend).send("Thoreau: Docker Sandbox", "done", onClick)

        assertEquals(1, backend.sent.size)
        assertEquals("Thoreau: Docker Sandbox" to "done", backend.sent[0].first to backend.sent[0].second)
        assertSame(onClick, backend.sent[0].third)
    }

    @Test
    fun `closing closes the backend`() {
        val backend = FakeBackend()

        OsNotifications(backend).close()

        assertEquals(1, backend.closed)
    }
}
