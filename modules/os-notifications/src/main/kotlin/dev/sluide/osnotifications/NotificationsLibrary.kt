package dev.sluide.osnotifications

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Structure

/** The native library's name: `libsluidenotifications.dylib`, from the class path folder of the platform. */
internal const val LIBRARY_NAME = "sluidenotifications"

/** Texts cross as UTF-8 C strings. */
internal val LIBRARY_OPTIONS = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")

/** Return codes of the native functions. */
internal const val NATIVE_OK = 0
internal const val NATIVE_NO_BUNDLE = 1
internal const val NATIVE_EXCEPTION = 2
internal const val NATIVE_NOT_SET_UP = 3

/** Kinds of [NativeEvent]. */
internal const val EVENT_ANSWERED = 1
internal const val EVENT_SETTINGS = 2
internal const val EVENT_CLICKED = 3

/** The size of [NativeEvent.text], its NUL included. */
internal const val EVENT_TEXT_SIZE = 512

/**
 * The macOS notifications library (`src/main/objc/notifications.m`, ADR 0221): every call into
 * `UNUserNotificationCenter` and every block and delegate method macOS calls. Each function returns [NATIVE_OK],
 * [NATIVE_NO_BUNDLE], [NATIVE_EXCEPTION] (an Objective-C exception it caught) or [NATIVE_NOT_SET_UP].
 */
internal interface NotificationsLibrary : Library {
    /** Gets the center and sets the delegate, once; [NATIVE_NO_BUNDLE] without asking for it outside an app bundle. */
    fun sluideSetUp(): Int

    /** Asks for alerts; the answer comes as an [EVENT_ANSWERED] event. */
    fun sluideRequestAuthorization(): Int

    /** Reads the stored permission; it comes as an [EVENT_SETTINGS] event. */
    fun sluideReadSettings(): Int

    fun sluidePost(
        identifier: String,
        title: String,
        body: String,
    ): Int

    /** Waits up to [timeoutMillis] for the next event and fills [event]: 1 when it did, 0 on a timeout. */
    fun sluideNextEvent(
        event: NativeEvent,
        timeoutMillis: Int,
    ): Int
}

/** Loads the library; throws an [UnsatisfiedLinkError] where it is missing (every system but macOS). */
internal fun loadNotificationsLibrary(): NotificationsLibrary =
    Native.load(LIBRARY_NAME, NotificationsLibrary::class.java, LIBRARY_OPTIONS)

/** `SluideEvent` of the native library, field by field. */
@Structure.FieldOrder("number", "kind", "granted", "hasError", "text")
internal class NativeEvent : Structure() {
    /** Answered: the error's code; settings: the `UNAuthorizationStatus`. */
    @JvmField var number: Long = 0

    @JvmField var kind: Int = 0

    /** Answered: 1 when granted. */
    @JvmField var granted: Int = 0

    /** Answered: 1 when macOS gave an error. */
    @JvmField var hasError: Int = 0

    /** Answered with an error: its domain; clicked: the identifier. UTF-8, NUL-terminated. */
    @JvmField var text: ByteArray = ByteArray(EVENT_TEXT_SIZE)
}
