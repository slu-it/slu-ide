package dev.sluide.osnotifications

import java.lang.System.Logger.Level.WARNING

private val log = System.getLogger(EventPump::class.java.name)

/** How long one wait for an event lasts; the pump waits again right after. */
private const val WAIT_MILLIS = 60_000

/**
 * Takes the native library's events (ADR 0221) and hands them to [events], in order, on the thread that runs it: macOS
 * only puts them into a native queue, so no Java code runs on its threads.
 */
internal class EventPump(
    private val nextEvent: (NativeEvent, Int) -> Int,
    private val events: CenterEvents,
    private val waitMillis: Int = WAIT_MILLIS,
) : Runnable {
    private val event = NativeEvent()

    /** Pumps until its thread is interrupted, which it notices after a wait (the native wait is not interruptible). */
    override fun run() {
        while (!Thread.currentThread().isInterrupted) pumpOnce()
    }

    /** Waits for one event and delivers it; what the delivery throws is logged by its class (it may quote texts). */
    fun pumpOnce() {
        if (nextEvent(event, waitMillis) == 0) return
        try {
            deliver()
        } catch (e: Throwable) {
            log.log(WARNING, "A notification event failed: {0}", e.javaClass.name)
        }
    }

    private fun deliver() {
        // The library zeroes the text field past the text.
        val text = event.text.toString(Charsets.UTF_8).substringBefore('\u0000')
        when (event.kind) {
            EVENT_ANSWERED -> {
                // The format the refusal is logged in: "UNErrorDomain 1".
                val refusal = if (event.hasError != 0) "$text ${event.number}" else null
                events.answered(event.granted != 0, refusal)
            }

            EVENT_SETTINGS -> {
                events.settingsRead(event.number)
            }

            EVENT_CLICKED -> {
                events.clicked(text)
            }
        }
    }
}
