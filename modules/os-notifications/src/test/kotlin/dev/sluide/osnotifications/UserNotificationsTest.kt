package dev.sluide.osnotifications

import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The native library with its test entry points, which exist only for this test (`notifications.m`). */
internal interface NotificationsTestLibrary : NotificationsLibrary {
    /** The authorization block's answer from a GCD worker; an `NSError` of [domain] and [code] unless [domain] is null. */
    fun sluideTestAnswer(
        granted: Int,
        domain: String?,
        code: Long,
    ): Int

    /** The settings block with nil settings, from a GCD worker. */
    fun sluideTestSettings(): Int

    /** The options the delegate's willPresent passed to its handler, -1 when it did not call it. */
    fun sluideTestPresent(otherThread: IntByReference): Long

    /**
     * How often the delegate's didReceive called its handler: with a nil response, or with one that raises when read
     * unless [raising] is 0.
     */
    fun sluideTestReceive(
        raising: Int,
        otherThread: IntByReference,
    ): Int

    /** The set-up's bundle rule: 1 for an app bundle, 0 if not. */
    fun sluideTestIsAppBundle(
        path: String?,
        identifier: String?,
    ): Int

    /** Raises an `NSException` inside the exported functions' guard. */
    fun sluideTestRaise(): Int
}

/** What the test entry points answer when they ran on a GCD worker, not on the calling thread. */
private const val OTHER_THREAD = 1

/** The native queue's size (`SLUIDE_QUEUE_SIZE`). */
private const val QUEUE_SIZE = 128

/**
 * The native library on macOS only (CI's macOS job), built by the module's build. The test JVM has neither an app
 * bundle nor the permission, so nothing here gets the notification center: the entry points drive the real blocks and
 * delegate from a GCD worker thread, as macOS does. What needs both (the set-up past the bundle check, asking, reading
 * the settings and posting) is checked by hand in `Thoreau.app`.
 */
@EnabledOnOs(OS.MAC)
class UserNotificationsTest {
    private val library = Native.load(LIBRARY_NAME, NotificationsTestLibrary::class.java, LIBRARY_OPTIONS)
    private val recorded = RecordedEvents()

    // Each test starts and ends with an empty queue, so no test depends on another's events.
    @BeforeEach
    @AfterEach
    fun drain() {
        val event = NativeEvent()
        while (library.sluideNextEvent(event, 0) == 1) {
            // Events a test left.
        }
    }

    /** Hands the next event within [waitMillis] to [recorded]. */
    private fun pumpOnce(waitMillis: Int = 2000) = EventPump(library::sluideNextEvent, recorded, waitMillis).pumpOnce()

    @Test
    fun `the test JVM has no app bundle, so the set-up answers false without getting the center`() {
        assertEquals(NATIVE_NO_BUNDLE, library.sluideSetUp())
        assertFalse(UserNotifications().setUp(RecordedEvents()))
    }

    @Test
    fun `before a set-up nothing is asked, read or posted`() {
        assertEquals(
            listOf(NATIVE_NOT_SET_UP, NATIVE_NOT_SET_UP, NATIVE_NOT_SET_UP),
            listOf(
                library.sluideRequestAuthorization(),
                library.sluideReadSettings(),
                library.sluidePost("i", "t", "b"),
            ),
        )
    }

    @Test
    fun `a grant answered on a GCD thread arrives as an event`() {
        assertEquals(OTHER_THREAD, library.sluideTestAnswer(1, null, 0))
        pumpOnce()

        assertEquals(listOf("answered(true, null)"), recorded.calls)
    }

    @Test
    fun `a refusal arrives with its error's domain and code`() {
        assertEquals(OTHER_THREAD, library.sluideTestAnswer(0, "UNErrorDomain", 1))
        pumpOnce()

        assertEquals(listOf("answered(false, UNErrorDomain 1)"), recorded.calls)
    }

    @Test
    fun `answers arrive in the order macOS gave them`() {
        library.sluideTestAnswer(1, null, 0)
        library.sluideTestAnswer(0, "A", 1)
        library.sluideTestAnswer(0, "B", 2)
        repeat(3) { pumpOnce() }

        assertEquals(listOf("answered(true, null)", "answered(false, A 1)", "answered(false, B 2)"), recorded.calls)
    }

    @Test
    fun `a full queue drops the newest events, also across the end of the ring`() {
        val event = NativeEvent()
        // Moves the ring's head off its start, so that the full queue wraps around.
        repeat(5) { library.sluideTestAnswer(1, null, 0) }
        repeat(5) { library.sluideNextEvent(event, 2000) }

        for (code in 0..QUEUE_SIZE) library.sluideTestAnswer(0, "D", code.toLong())
        val codes = mutableListOf<Long>()
        // No signal can show that the dropped event never comes: a short wait for it ends the loop.
        while (library.sluideNextEvent(event, 300) == 1) codes += event.number

        assertEquals((0L until QUEUE_SIZE).toList(), codes)
    }

    @Test
    fun `a long refusal domain is cut before the character that does not fit`() {
        library.sluideTestAnswer(0, "é".repeat(300), 1)
        pumpOnce()

        // 511 bytes fit beside the NUL: 255 two-byte characters, not half of the 256th.
        assertEquals(listOf("answered(false, ${"é".repeat(255)} 1)"), recorded.calls)
    }

    @Test
    fun `nil settings arrive as not determined`() {
        assertEquals(OTHER_THREAD, library.sluideTestSettings())
        pumpOnce()

        assertEquals(listOf("settingsRead(0)"), recorded.calls)
    }

    @Test
    fun `the delegate shows a notification as a banner and in the list while Thoreau is active`() {
        val otherThread = IntByReference()

        assertEquals(24L, library.sluideTestPresent(otherThread))
        assertEquals(OTHER_THREAD, otherThread.value)
    }

    @ParameterizedTest(name = "raising when read: {0}")
    @ValueSource(ints = [0, 1])
    fun `a response without a notification, or one that raises when read, clicks nothing and completes once`(
        raising: Int,
    ) {
        val otherThread = IntByReference()

        assertEquals(1, library.sluideTestReceive(raising, otherThread))
        // No signal can show that no event comes: a short wait for one.
        pumpOnce(waitMillis = 300)

        assertEquals(OTHER_THREAD, otherThread.value)
        assertEquals(emptyList(), recorded.calls)
    }

    @ParameterizedTest
    @CsvSource(
        "/Applications/Thoreau.app, dev.sluide.ide, 1",
        "/Volumes/Thoreau/Thoreau.app, dev.sluide.ide, 1",
        "/Applications/Thoreau.app, , 0",
        // The java launcher of some JDKs carries an identifier of its own; its folder is no app.
        "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home/bin, net.java.openjdk.java, 0",
        "/Applications/Thoreau.application, dev.sluide.ide, 0",
        ", dev.sluide.ide, 0",
    )
    fun `only an app bundle with an identifier counts`(
        path: String?,
        identifier: String?,
        expected: Int,
    ) {
        assertEquals(expected, library.sluideTestIsAppBundle(path, identifier))
    }

    @Test
    fun `an Objective-C exception is caught and reported by its code`() {
        assertEquals(NATIVE_EXCEPTION, library.sluideTestRaise())
    }
}
