package dev.sluide.osnotifications

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * Thoreau's operating system notifications (ADR 0221), one instance for the app: it holds no window state, only the
 * clicks the windows hand in. Spring closes it at app exit; [close] stops waiting work.
 */
@Component
class OsNotifications internal constructor(
    internal val backend: NotificationBackend,
) : AutoCloseable {
    @Autowired
    constructor() : this(NotificationBackends.forPlatform())

    /**
     * Shows [title] and [message]; any thread, returns at once. [onClick] runs at most once, on any thread, when the
     * user clicks the notification.
     */
    fun send(
        title: String,
        message: String,
        onClick: () -> Unit,
    ) = backend.send(title, message, onClick)

    override fun close() = backend.close()
}

/** How one operating system shows notifications. */
internal interface NotificationBackend : AutoCloseable {
    /** As [OsNotifications.send]. */
    fun send(
        title: String,
        message: String,
        onClick: () -> Unit,
    )

    override fun close()
}

/** A system without notifications: nothing is shown. */
internal object NoNotifications : NotificationBackend {
    override fun send(
        title: String,
        message: String,
        onClick: () -> Unit,
    ) = Unit

    override fun close() = Unit
}

/** The backend of the running system. */
internal object NotificationBackends {
    fun forPlatform(osName: String = System.getProperty("os.name")): NotificationBackend =
        when {
            osName.startsWith("Mac") -> MacNotificationCenter()
            osName.startsWith("Linux") -> NotifySendBackend()
            else -> NoNotifications
        }
}
