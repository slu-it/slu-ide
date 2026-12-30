package dev.sluide.osnotifications

import dev.sluide.testsupport.LogCapture
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class EventPumpTest {
    private val recorded = RecordedEvents()

    /** The library's next-event function: each fill is one event, then only timeouts (0) that leave the event as it was. */
    private class FakeNextEvent(
        vararg fills: (NativeEvent) -> Unit,
    ) : (NativeEvent, Int) -> Int {
        private val pending = ArrayDeque(fills.toList())
        val timeouts = mutableListOf<Int>()

        override fun invoke(
            event: NativeEvent,
            timeoutMillis: Int,
        ): Int {
            timeouts += timeoutMillis
            val next = pending.removeFirstOrNull() ?: return 0
            next(event)
            return 1
        }
    }

    private fun pumped(
        times: Int,
        vararg fills: (NativeEvent) -> Unit,
        events: CenterEvents = recorded,
    ): FakeNextEvent {
        val next = FakeNextEvent(*fills)
        val pump = EventPump(next, events, waitMillis = 1234)
        repeat(times) { pump.pumpOnce() }
        return next
    }

    @Test
    fun `each kind of event reaches the events decoded, in order`() {
        pumped(
            5,
            { fill(it, EVENT_ANSWERED, granted = 1) },
            { fill(it, EVENT_ANSWERED, number = 1, hasError = 1, text = "UNErrorDomain") },
            { fill(it, EVENT_ANSWERED) },
            { fill(it, EVENT_SETTINGS, number = 2) },
            { fill(it, EVENT_CLICKED, text = "Thoreau: ä ✓ 🎉") },
        )

        assertEquals(
            listOf(
                "answered(true, null)",
                "answered(false, UNErrorDomain 1)",
                "answered(false, null)",
                "settingsRead(2)",
                "clicked(Thoreau: ä ✓ 🎉)",
            ),
            recorded.calls,
        )
    }

    @Test
    fun `the event has the layout of the native library's SluideEvent`() {
        val event = NativeEvent()
        fill(event, EVENT_ANSWERED, number = 0x0102030405060708, granted = 1, hasError = 1, text = "UNErrorDomain")

        event.write()

        // notifications.m: int64_t number, int32_t kind, granted and hasError, char text[512], padded to a multiple of 8.
        val memory = event.pointer
        assertEquals(
            listOf<Any>(536, 0x0102030405060708, EVENT_ANSWERED, 1, 1, "UNErrorDomain"),
            listOf(
                event.size(),
                memory.getLong(0),
                memory.getInt(8),
                memory.getInt(12),
                memory.getInt(16),
                memory.getString(20),
            ),
        )
    }

    @Test
    fun `a pump whose thread is interrupted ends after the wait`() {
        var waits = 0
        // The native wait is not interruptible: it returns at its timeout, here at once.
        val pump =
            EventPump({ _, _ ->
                waits++
                Thread.currentThread().interrupt()
                0
            }, recorded)

        val thread = Thread.ofPlatform().daemon().start(pump)
        thread.join(10_000)

        assertFalse(thread.isAlive)
        assertEquals(1, waits)
    }

    @Test
    fun `an event of an unknown kind is ignored`() {
        pumped(2, { fill(it, 99, number = 2, granted = 1, text = "x") }, { fill(it, EVENT_SETTINGS, number = 1) })

        assertEquals(listOf("settingsRead(1)"), recorded.calls)
    }

    @Test
    fun `a timeout delivers nothing, not even the event left from before, and the pump waits the given time`() {
        val next = pumped(3, { fill(it, EVENT_CLICKED, text = "id") })

        assertEquals(listOf("clicked(id)"), recorded.calls)
        assertEquals(listOf(1234, 1234, 1234), next.timeouts)
    }

    @Test
    fun `an event whose delivery throws is logged by its class, and the next event is delivered`() {
        val throwing =
            object : CenterEvents by recorded {
                override fun clicked(identifier: String) {
                    if (identifier == "secret") throw IllegalStateException("secret detail")
                    recorded.clicked(identifier)
                }
            }
        LogCapture(EventPump::class.java.name).use { log ->
            pumped(
                2,
                { fill(it, EVENT_CLICKED, text = "secret") },
                { fill(it, EVENT_CLICKED, text = "next") },
                events = throwing,
            )

            assertEquals(
                listOf(Level.WARNING to "A notification event failed: java.lang.IllegalStateException"),
                log.lines.toList(),
            )
        }
        assertEquals(listOf("clicked(next)"), recorded.calls)
    }
}
