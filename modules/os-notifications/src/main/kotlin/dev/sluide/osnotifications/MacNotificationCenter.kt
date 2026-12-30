package dev.sluide.osnotifications

import dev.sluide.backgroundtasks.NamedThreads
import java.lang.System.Logger.Level.WARNING
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

private val log = System.getLogger(MacNotificationCenter::class.java.name)

/** How many posted notifications keep their click. */
private const val MAX_CLICKS = 100

/** How many sends wait for the answer to the permission, the latest. */
private const val MAX_PENDING = 100

/** `UNAuthorizationStatusNotDetermined` and `UNAuthorizationStatusDenied`; the others allow notifications. */
private const val NOT_DETERMINED = 0L
private const val DENIED = 1L

/** What macOS tells the macOS backend, on the event thread of [UserNotifications], in order. */
internal interface CenterEvents {
    /** The answer to [CenterNatives.requestAuthorization]: whether granted, and the error macOS gave or `null`. */
    fun answered(
        granted: Boolean,
        refusal: String?,
    )

    /** The stored `UNAuthorizationStatus` that [CenterNatives.readSettings] read. */
    fun settingsRead(status: Long)

    /** The user clicked the notification posted under [identifier]. */
    fun clicked(identifier: String)
}

/**
 * What the macOS backend needs of `UNUserNotificationCenter`: [UserNotifications] over the native library, a fake in
 * tests.
 */
internal interface CenterNatives {
    /**
     * Gets the center and gives it a delegate that tells [events]; `false`, without asking for the center, when
     * Thoreau does not run from an app bundle.
     */
    fun setUp(events: CenterEvents): Boolean

    /** Asks for the permission to show alerts; macOS asks the user only the first time and then gives that answer. */
    fun requestAuthorization()

    /** Reads the stored permission, which goes to [CenterEvents.settingsRead]. */
    fun readSettings()

    /** Shows [title] and [message] under [identifier], at once and without a sound. */
    fun post(
        identifier: String,
        title: String,
        message: String,
    )
}

/**
 * Notifications on macOS (ADR 0221), posted by Thoreau itself, so they show its name and icon. The center is set up at
 * the first send, on [executor]. Each send asks for the permission and waits in a queue for the answer: granted posts
 * all that wait; refused by macOS (an error) drops them; not granted without an error reads the stored permission,
 * which drops them when the user denied it, posts them when allowed, and keeps them while the user has not decided.
 * Denied and refused are logged once each (never with the texts); a request or a read that fails is logged by its
 * exception class each time. The clicks of the latest [MAX_CLICKS] posted
 * notifications are kept; each runs at most once.
 */
internal class MacNotificationCenter(
    private val natives: CenterNatives = UserNotifications(),
    private val executor: Executor = NamedThreads.single("OS notifications"),
    private val warn: (String) -> Unit = { log.log(WARNING, it) },
) : NotificationBackend {
    private class Pending(
        val identifier: String,
        val title: String,
        val message: String,
        val onClick: () -> Unit,
    )

    /** Why there are no notifications; each is logged once. */
    private enum class Refusal { UNAVAILABLE, DENIED, REFUSED }

    /** Whether [natives] are set up, `null` before the first send; [executor] only. */
    private var ready: Boolean? = null

    /** Guards [pending] and [clicks]; answers and clicks come on the event thread. */
    private val lock = Any()

    /** Sent, waiting for the answer to the permission; the latest [MAX_PENDING]. */
    private val pending = mutableListOf<Pending>()

    /** The click of each posted notification by its identifier, the oldest first. */
    private val clicks = LinkedHashMap<String, () -> Unit>()

    private val warned = ConcurrentHashMap.newKeySet<Refusal>()

    override fun send(
        title: String,
        message: String,
        onClick: () -> Unit,
    ) {
        executor.execute {
            if (setUp()) {
                synchronized(lock) {
                    pending += Pending(UUID.randomUUID().toString(), title, message, onClick)
                    // In case macOS never answers.
                    if (pending.size > MAX_PENDING) pending.removeFirst()
                }
                tryNative("Asking for the notification permission", natives::requestAuthorization)
            }
        }
    }

    private fun setUp(): Boolean = ready ?: trySetUp().also { ready = it }

    private fun trySetUp(): Boolean =
        try {
            natives.setUp(events).also {
                if (!it) warnOnce(Refusal.UNAVAILABLE, "Thoreau does not run from its app bundle")
            }
        } catch (e: Throwable) {
            // A native library that cannot be loaded is an Error.
            warnOnce(Refusal.UNAVAILABLE, "the notification center could not be set up (${e.javaClass.name})")
            false
        }

    /** What macOS tells, on the event thread. */
    private val events =
        object : CenterEvents {
            override fun answered(
                granted: Boolean,
                refusal: String?,
            ) = this@MacNotificationCenter.answered(granted, refusal)

            override fun settingsRead(status: Long) = this@MacNotificationCenter.settingsRead(status)

            override fun clicked(identifier: String) = this@MacNotificationCenter.clicked(identifier)
        }

    private fun answered(
        granted: Boolean,
        refusal: String?,
    ) {
        when {
            granted -> {
                takePending().forEach(::post)
            }

            // Denied, or not decided yet while the first prompt is open: only the stored permission tells.
            refusal == null -> {
                tryNative("Reading the notification permission", natives::readSettings)
            }

            else -> {
                takePending()
                warnOnce(Refusal.REFUSED, "macOS refused them ($refusal)")
            }
        }
    }

    private fun settingsRead(status: Long) {
        when (status) {
            // The user has not decided yet: the answer to the first request will come.
            NOT_DETERMINED -> {}

            DENIED -> {
                takePending()
                warnOnce(Refusal.DENIED, "they are not allowed for Thoreau (System Settings → Notifications)")
            }

            else -> {
                takePending().forEach(::post)
            }
        }
    }

    private fun takePending(): List<Pending> = synchronized(lock) { pending.toList().also { pending.clear() } }

    private fun post(notification: Pending) {
        synchronized(lock) {
            clicks[notification.identifier] = notification.onClick
            if (clicks.size > MAX_CLICKS) clicks.remove(clicks.keys.first())
        }
        try {
            natives.post(notification.identifier, notification.title, notification.message)
        } catch (e: Exception) {
            // Not the message: it may quote the notification's texts.
            warn("A notification could not be posted: ${e.javaClass.name}")
        }
    }

    private fun clicked(identifier: String) {
        val onClick = synchronized(lock) { clicks.remove(identifier) } ?: return
        try {
            onClick()
        } catch (e: Exception) {
            // Not the message: it may quote the notification's texts.
            warn("A notification's click failed: ${e.javaClass.name}")
        }
    }

    /** Runs [call]; a failure is logged by its exception class, and later sends and answers go on. */
    private fun tryNative(
        what: String,
        call: () -> Unit,
    ) {
        try {
            call()
        } catch (e: Exception) {
            warn("$what failed: ${e.javaClass.name}")
        }
    }

    private fun warnOnce(
        refusal: Refusal,
        why: String,
    ) {
        if (warned.add(refusal)) warn("No OS notifications: $why")
    }

    override fun close() = Unit
}
