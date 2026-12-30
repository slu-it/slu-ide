package dev.sluide.osnotifications

import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [UserNotifications] over a fake of the native library, on every system; the real library is in UserNotificationsTest. */
class UserNotificationsCodesTest {
    /**
     * Answers with the codes the test sets, as notifications.m does: [NATIVE_OK], or [NATIVE_NO_BUNDLE] from the set-up
     * only, [NATIVE_EXCEPTION] and [NATIVE_NOT_SET_UP] from any call. Events are given by the test.
     */
    private class FakeLibrary(
        val setUpCode: Int = NATIVE_OK,
        val callCode: Int = NATIVE_OK,
    ) : NotificationsLibrary {
        var setUps = 0
        var requests = 0
        var reads = 0
        val posted = mutableListOf<List<String>>()
        val events = LinkedBlockingQueue<(NativeEvent) -> Unit>()

        override fun sluideSetUp(): Int {
            setUps++
            return setUpCode
        }

        override fun sluideRequestAuthorization(): Int {
            requests++
            return callCode
        }

        override fun sluideReadSettings(): Int {
            reads++
            return callCode
        }

        override fun sluidePost(
            identifier: String,
            title: String,
            body: String,
        ): Int {
            posted += listOf(identifier, title, body)
            return callCode
        }

        /** The thread that waited for an event last. */
        @Volatile var waiting: Thread? = null

        // Like the native wait, not interruptible: an interrupt ends the wait as a timeout, the flag kept.
        override fun sluideNextEvent(
            event: NativeEvent,
            timeoutMillis: Int,
        ): Int {
            waiting = Thread.currentThread()
            val next =
                try {
                    events.poll(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    null
                } ?: return 0
            next(event)
            return 1
        }
    }

    private val started = mutableListOf<Runnable>()

    private fun natives(library: FakeLibrary) = UserNotifications({ library }, startThread = { started += it })

    @Test
    fun `the library is loaded at the first set-up, once`() {
        var loads = 0
        val natives =
            UserNotifications({
                loads++
                FakeLibrary()
            }, startThread = {})
        val beforeTheSetUp = loads

        natives.setUp(RecordedEvents())
        natives.setUp(RecordedEvents())
        natives.requestAuthorization()

        assertEquals(0, beforeTheSetUp)
        assertEquals(1, loads)
    }

    @Test
    fun `a set-up that succeeds starts one event thread, also when set up twice`() {
        val library = FakeLibrary()
        val natives = natives(library)

        assertTrue(natives.setUp(RecordedEvents()))
        assertTrue(natives.setUp(RecordedEvents()))

        assertEquals(2, library.setUps)
        assertEquals(1, started.size)
    }

    @Test
    fun `the event thread hands the library's events to the set-up's events, on that thread`() {
        val library = FakeLibrary()
        val delivered = CountDownLatch(1)
        var deliveredOn: String? = null
        val recorded =
            object : CenterEvents by RecordedEvents() {
                override fun clicked(identifier: String) {
                    if (identifier != "the id") return
                    deliveredOn = Thread.currentThread().name
                    delivered.countDown()
                }
            }
        // The default thread starter.
        val natives = UserNotifications({ library })

        natives.setUp(recorded)
        library.events += { fill(it, EVENT_CLICKED, text = "the id") }

        try {
            assertTrue(delivered.await(10, TimeUnit.SECONDS))
            assertEquals("OS notification events", deliveredOn)
        } finally {
            // Ends the pump (EventPumpTest); its idle NamedThreads thread ends a minute later.
            library.waiting?.interrupt()
        }
    }

    @Test
    fun `outside an app bundle the set-up answers false and starts no thread`() {
        val natives = natives(FakeLibrary(setUpCode = NATIVE_NO_BUNDLE))

        assertFalse(natives.setUp(RecordedEvents()))
        assertEquals(0, started.size)
    }

    @ParameterizedTest
    @ValueSource(ints = [NATIVE_EXCEPTION, NATIVE_NOT_SET_UP, 7])
    fun `a set-up that fails throws, naming the call and the code, and starts no thread`(code: Int) {
        val natives = natives(FakeLibrary(setUpCode = code))

        val failure = assertFailsWith<IllegalStateException> { natives.setUp(RecordedEvents()) }

        assertEquals("The notification library's set-up returned $code", failure.message)
        assertEquals(0, started.size)
    }

    @Test
    fun `asking, reading and posting call the library, the texts unchanged`() {
        val library = FakeLibrary()
        val natives = natives(library)
        natives.setUp(RecordedEvents())

        natives.requestAuthorization()
        natives.readSettings()
        natives.post("id", "Thoreau: ä ✓ 🎉", "\"<b>\" \\074")

        assertEquals(1, library.requests)
        assertEquals(1, library.reads)
        assertEquals(listOf(listOf("id", "Thoreau: ä ✓ 🎉", "\"<b>\" \\074")), library.posted)
    }

    @ParameterizedTest
    @ValueSource(ints = [NATIVE_EXCEPTION, NATIVE_NOT_SET_UP])
    fun `asking, reading or posting that fails throws, naming the call and the code but never the texts`(code: Int) {
        val natives = natives(FakeLibrary(callCode = code))
        natives.setUp(RecordedEvents())

        val messages =
            listOf(
                assertFailsWith<IllegalStateException> { natives.requestAuthorization() },
                assertFailsWith<IllegalStateException> { natives.readSettings() },
                assertFailsWith<IllegalStateException> { natives.post("secret id", "secret title", "secret body") },
            ).map { it.message }

        assertEquals(
            listOf(
                "The notification library's authorization request returned $code",
                "The notification library's settings read returned $code",
                "The notification library's post returned $code",
            ),
            messages,
        )
    }

    @Test
    @DisabledOnOs(OS.MAC)
    fun `without the library, the backend logs once that the center could not be set up`() {
        val warnings = mutableListOf<String>()
        val center = MacNotificationCenter(UserNotifications(), executor = { it.run() }, warn = { warnings += it })

        center.send("t", "m") {}
        center.send("t", "m") {}

        assertEquals(
            listOf(
                "No OS notifications: the notification center could not be set up (java.lang.UnsatisfiedLinkError)",
            ),
            warnings,
        )
    }
}
