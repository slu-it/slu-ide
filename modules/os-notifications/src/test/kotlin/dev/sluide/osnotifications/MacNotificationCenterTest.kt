package dev.sluide.osnotifications

import dev.sluide.testsupport.LogCapture
import java.util.UUID
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A title the fake fails to post. */
private const val FAILING = "fails"

/** `UNAuthorizationStatusNotDetermined`, `Denied` and `Authorized`. */
private const val NOT_DETERMINED = 0L
private const val STATUS_DENIED = 1L
private const val AUTHORIZED = 2L

private const val DENIED = "No OS notifications: they are not allowed for Thoreau (System Settings → Notifications)"

class MacNotificationCenterTest {
    /** Records the calls; the answers and clicks are given by the test through the events [setUp] got. */
    private class FakeNatives(
        val bundle: Boolean = true,
        val failure: Throwable? = null,
    ) : CenterNatives {
        /** How many of the next requests or settings reads throw. */
        var failingRequests = 0
        var failingReads = 0
        var setUps = 0
        var requests = 0
        var settingsReads = 0
        val posted = mutableListOf<Triple<String, String, String>>()
        lateinit var events: CenterEvents

        override fun setUp(events: CenterEvents): Boolean {
            setUps++
            failure?.let { throw it }
            this.events = events
            return bundle
        }

        override fun requestAuthorization() {
            requests++
            if (failingRequests-- > 0) throw IllegalStateException("secret detail")
        }

        override fun readSettings() {
            settingsReads++
            if (failingReads-- > 0) throw IllegalStateException("secret detail")
        }

        override fun post(
            identifier: String,
            title: String,
            message: String,
        ) {
            if (title == FAILING) throw IllegalStateException("secret detail")
            posted += Triple(identifier, title, message)
        }

        val identifiers get() = posted.map { it.first }
    }

    private val warnings = mutableListOf<String>()

    private fun center(natives: FakeNatives) =
        MacNotificationCenter(natives, executor = { it.run() }, warn = { warnings += it })

    @Test
    fun `the center is set up at the first send, off the calling thread`() {
        val natives = FakeNatives()
        val queued = mutableListOf<Runnable>()
        val center = MacNotificationCenter(natives, executor = { queued += it }, warn = { warnings += it })

        center.send("t", "m") {}
        assertEquals(0, natives.setUps)
        queued.forEach { it.run() }

        assertEquals(1, natives.setUps)
        assertEquals(1, natives.requests)
    }

    @Test
    fun `each send asks for the permission, the center is set up once`() {
        val natives = FakeNatives()
        val center = center(natives)

        center.send("t", "m") {}
        center.send("t", "m") {}

        assertEquals(1, natives.setUps)
        assertEquals(2, natives.requests)
    }

    @Test
    fun `without an app bundle nothing is asked or posted, and that is logged once`() {
        val natives = FakeNatives(bundle = false)
        val center = center(natives)

        center.send("t", "m") {}
        center.send("t", "m") {}

        assertEquals(1, natives.setUps)
        assertEquals(0, natives.requests)
        assertEquals(listOf("No OS notifications: Thoreau does not run from its app bundle"), warnings)
    }

    @Test
    fun `a set-up that fails is logged once by its exception, and nothing is asked`() {
        val natives = FakeNatives(failure = UnsatisfiedLinkError("secret detail"))
        val center = center(natives)

        center.send("t", "m") {}
        center.send("t", "m") {}

        assertEquals(1, natives.setUps)
        assertEquals(0, natives.requests)
        assertEquals(
            listOf(
                "No OS notifications: the notification center could not be set up (java.lang.UnsatisfiedLinkError)",
            ),
            warnings,
        )
    }

    @Test
    fun `what was sent before the answer is posted once granted, in order, each under a UUID of its own`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send("Thoreau: one", "first") {}
        center.send("Thoreau: two", "second") {}

        natives.events.answered(true, null)
        natives.events.answered(true, null)

        assertEquals(
            listOf("Thoreau: one" to "first", "Thoreau: two" to "second"),
            natives.posted.map {
                it.second to
                    it.third
            },
        )
        assertEquals(2, natives.identifiers.toSet().size)
        natives.identifiers.forEach { assertEquals(it, UUID.fromString(it).toString()) }
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `a request that fails is logged by its exception, and later sends still ask and are posted`() {
        val natives = FakeNatives().apply { failingRequests = 1 }
        // As NamedThreads: what a task throws ends only that task.
        val escaped = mutableListOf<Throwable>()
        val center =
            MacNotificationCenter(
                natives,
                executor = { runCatching(it::run).onFailure(escaped::add) },
                warn = { warnings += it },
            )

        center.send("t", "first") {}
        center.send("t", "second") {}
        natives.events.answered(true, null)

        assertEquals(listOf("Asking for the notification permission failed: java.lang.IllegalStateException"), warnings)
        assertEquals(emptyList(), escaped)
        assertEquals(2, natives.requests)
        assertEquals(listOf("first", "second"), natives.posted.map { it.third })
    }

    @Test
    fun `a settings read that fails is logged by its exception, and later answers still count`() {
        val natives = FakeNatives().apply { failingReads = 1 }
        val center = center(natives)
        center.send("t", "m") {}

        val escaped = runCatching { natives.events.answered(false, null) }.exceptionOrNull()
        natives.events.answered(true, null)

        assertEquals(listOf("Reading the notification permission failed: java.lang.IllegalStateException"), warnings)
        assertEquals(null, escaped)
        assertEquals(listOf("m"), natives.posted.map { it.third })
    }

    @Test
    fun `not granted without an error, the stored permission is read`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send("t", "m") {}

        natives.events.answered(false, null)

        assertEquals(1, natives.settingsReads)
    }

    @Test
    fun `denied by the user as stored, nothing is posted, not even after a later grant, and that is logged once`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send("t", "m") {}

        natives.events.answered(false, null)
        natives.events.settingsRead(STATUS_DENIED)
        natives.events.settingsRead(STATUS_DENIED)
        natives.events.answered(true, null)

        assertEquals(emptyList(), natives.posted)
        assertEquals(listOf(DENIED), warnings)
    }

    // Two sessions notify while the first-run prompt is open: a second request may be answered "not granted, no
    // error" before the user decides (unrecorded; macOS's stored status then still says not determined).
    @Test
    fun `while the user has not decided, nothing is dropped or logged, and a later grant posts it all`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send("Thoreau: one", "first") {}
        center.send("Thoreau: two", "second") {}

        natives.events.answered(false, null)
        natives.events.settingsRead(NOT_DETERMINED)
        val beforeTheGrant = natives.posted.toList()
        natives.events.answered(true, null)

        assertEquals(emptyList(), beforeTheGrant)
        assertEquals(listOf("first", "second"), natives.posted.map { it.third })
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `allowed by the time the permission is read, what waits is posted`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send("t", "m") {}

        natives.events.answered(false, null)
        natives.events.settingsRead(AUTHORIZED)
        natives.events.settingsRead(AUTHORIZED)

        assertEquals(listOf("m"), natives.posted.map { it.third })
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `only the latest 100 sends wait for the answer`() {
        val natives = FakeNatives()
        val center = center(natives)
        for (i in 0..100) center.send("t", "$i") {}

        natives.events.answered(true, null)

        assertEquals((1..100).map { "$it" }, natives.posted.map { it.third })
    }

    @Test
    fun `a notification that cannot be posted is logged by its exception, and the others are posted`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send(FAILING, "secret message") {}
        center.send("t", "m") {}

        natives.events.answered(true, null)

        assertEquals(listOf("m"), natives.posted.map { it.third })
        assertEquals(listOf("A notification could not be posted: java.lang.IllegalStateException"), warnings)
    }

    @Test
    fun `refused by macOS, nothing is posted, not even after a grant, and it is logged once apart from a denial`() {
        val natives = FakeNatives()
        val center = center(natives)
        center.send("secret title", "secret message") {}

        natives.events.answered(false, "UNErrorDomain 1")
        natives.events.answered(false, "UNErrorDomain 1")
        natives.events.answered(true, null)
        natives.events.answered(false, null)
        natives.events.settingsRead(STATUS_DENIED)

        assertEquals(emptyList(), natives.posted)
        assertEquals(listOf("No OS notifications: macOS refused them (UNErrorDomain 1)", DENIED), warnings)
    }

    @Test
    fun `a click runs its notification's action once`() {
        val natives = FakeNatives()
        val center = center(natives)
        val clicks = mutableListOf<String>()
        center.send("t", "one") { clicks += "one" }
        center.send("t", "two") { clicks += "two" }
        natives.events.answered(true, null)

        natives.events.clicked(natives.identifiers[1])
        natives.events.clicked(natives.identifiers[1])
        natives.events.clicked(UUID.randomUUID().toString())

        assertEquals(listOf("two"), clicks)
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `only the latest 100 clicks are kept`() {
        val natives = FakeNatives()
        val center = center(natives)
        val clicks = mutableListOf<Int>()
        for (i in 0..100) {
            center.send("t", "m") { clicks += i }
            natives.events.answered(true, null)
        }

        natives.identifiers.forEach(natives.events::clicked)

        assertEquals((1..100).toList(), clicks)
    }

    @Test
    fun `a click that throws is logged by its exception, and the next click still runs`() {
        val natives = FakeNatives()
        val center = center(natives)
        var clicked = false
        center.send("t", "m") { throw IllegalStateException("secret detail") }
        center.send("t", "m") { clicked = true }
        natives.events.answered(true, null)

        natives.identifiers.forEach(natives.events::clicked)

        assertEquals(listOf("A notification's click failed: java.lang.IllegalStateException"), warnings)
        assertTrue(clicked)
    }

    @Test
    fun `the warnings are logged as warnings`() {
        val natives = FakeNatives(bundle = false)
        LogCapture(MacNotificationCenter::class.java.name).use { log ->
            MacNotificationCenter(natives, executor = { it.run() }).send("t", "m") {}

            assertEquals(
                listOf(Level.WARNING to "No OS notifications: Thoreau does not run from its app bundle"),
                log.lines.toList(),
            )
        }
    }
}
