package dev.sluide.osnotifications

import dev.sluide.backgroundtasks.NamedThreads
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Starts [pump] on the event thread "OS notification events": a `NamedThreads` daemon platform thread (ADR 0060), as
 * the pump blocks in native code, which would pin a virtual thread's carrier.
 */
internal fun startEventThread(pump: Runnable) = NamedThreads.single("OS notification events").execute(pump)

/**
 * [CenterNatives] over the native library (ADR 0221), loaded at the first [setUp]. A successful set-up starts the event
 * thread once, which hands macOS's answers and clicks to the events of that set-up. A call the library reports as
 * failed throws an [IllegalStateException] that names the call and its code, never the texts.
 */
internal class UserNotifications(
    library: () -> NotificationsLibrary = ::loadNotificationsLibrary,
    private val startThread: (Runnable) -> Unit = ::startEventThread,
) : CenterNatives {
    private val native by lazy(library)

    private val started = AtomicBoolean()

    override fun setUp(events: CenterEvents): Boolean =
        when (val code = native.sluideSetUp()) {
            NATIVE_OK -> {
                if (started.compareAndSet(false, true)) startThread(EventPump(native::sluideNextEvent, events))
                true
            }

            NATIVE_NO_BUNDLE -> {
                false
            }

            else -> {
                failed("set-up", code)
            }
        }

    override fun requestAuthorization() = check("authorization request", native.sluideRequestAuthorization())

    override fun readSettings() = check("settings read", native.sluideReadSettings())

    override fun post(
        identifier: String,
        title: String,
        message: String,
    ) = check("post", native.sluidePost(identifier, title, message))

    private fun check(
        call: String,
        code: Int,
    ) {
        if (code != NATIVE_OK) failed(call, code)
    }

    private fun failed(
        call: String,
        code: Int,
    ): Nothing = throw IllegalStateException("The notification library's $call returned $code")
}
