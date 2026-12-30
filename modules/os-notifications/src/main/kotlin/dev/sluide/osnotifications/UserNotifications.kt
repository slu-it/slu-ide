package dev.sluide.osnotifications

import com.sun.jna.Callback
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.lang.System.Logger.Level.WARNING

private val log = System.getLogger(UserNotifications::class.java.name)

/** `UNAuthorizationOptionAlert`: no sound, no badge. */
private const val ALERT = 1L shl 2

/** `UNNotificationPresentationOptionList | UNNotificationPresentationOptionBanner`. */
internal const val BANNER_AND_LIST = (1L shl 3) or (1L shl 4)

/**
 * Whether Thoreau runs from an app bundle: the main bundle's [path] ends in `.app` and it has an [identifier]. The
 * Gradle test JVM and the plain jar do not (the `java` launcher may carry a bundle identifier, but its folder is no
 * app), and there `UNUserNotificationCenter` raises an Objective-C exception that ends the process.
 */
internal fun isAppBundle(
    path: String?,
    identifier: String?,
): Boolean = path?.endsWith(".app") == true && identifier != null

/** A method of the delegate: `void (id self, SEL _cmd, UNUserNotificationCenter *, id, void (^)(...))`. */
internal interface DelegateMethod : Callback {
    fun invoke(
        self: Pointer?,
        cmd: Pointer?,
        center: Pointer?,
        item: Pointer?,
        handler: Pointer?,
    )
}

/** The authorization answer: `void (^)(BOOL granted, NSError *error)`. */
internal interface AuthorizationAnswer : Callback {
    fun invoke(
        block: Pointer?,
        granted: Byte,
        error: Pointer?,
    )
}

/** The settings answer: `void (^)(UNNotificationSettings *settings)`. */
internal interface SettingsAnswer : Callback {
    fun invoke(
        block: Pointer?,
        settings: Pointer?,
    )
}

/** Runs [call] from native code: nothing it throws may cross into it. */
internal fun guarded(call: () -> Unit) {
    try {
        call()
    } catch (e: Throwable) {
        log.log(WARNING, "A notification callback failed: {0}", e.javaClass.name)
    }
}

/**
 * The center's delegate (ADR 0221): a class made at runtime from `NSObject`, once per process, its one instance and
 * the blocks that take the authorization and settings answers. All stay referenced for the app's life, as macOS may
 * call them any time. They tell the latest set-up's [events].
 */
internal object NotificationDelegate {
    private const val CLASS_NAME = "SluideOsNotificationsDelegate"

    /** Types of the delegate methods: void, self, _cmd, center, notification or response, block. */
    private const val METHOD_TYPES = "v@:@@@?"

    /** Nothing happened before the first set-up. */
    private val none =
        object : CenterEvents {
            override fun answered(
                granted: Boolean,
                refusal: String?,
            ) = Unit

            override fun settingsRead(status: Long) = Unit

            override fun clicked(identifier: String) = Unit
        }

    @Volatile
    var events: CenterEvents = none

    /** Shows a notification while Thoreau is the active app too (another of its windows has the focus). */
    private val willPresent =
        object : DelegateMethod {
            override fun invoke(
                self: Pointer?,
                cmd: Pointer?,
                center: Pointer?,
                item: Pointer?,
                handler: Pointer?,
            ) = guarded { handler?.let { callBlock(it, BANNER_AND_LIST) } }
        }

    private val didReceive =
        object : DelegateMethod {
            override fun invoke(
                self: Pointer?,
                cmd: Pointer?,
                center: Pointer?,
                item: Pointer?,
                handler: Pointer?,
            ) = guarded {
                try {
                    val request = ObjC.send(ObjC.send(item, "notification"), "request")
                    ObjC.string(ObjC.send(request, "identifier"))?.let(events::clicked)
                } finally {
                    handler?.let { callBlock(it) }
                }
            }
        }

    private val authorizationAnswer =
        object : AuthorizationAnswer {
            override fun invoke(
                block: Pointer?,
                granted: Byte,
                error: Pointer?,
            ) = guarded {
                val refusal = error?.let { "${ObjC.string(ObjC.send(it, "domain"))} ${ObjC.sendLong(it, "code")}" }
                events.answered(granted != 0.toByte(), refusal)
            }
        }

    private val settingsAnswer =
        object : SettingsAnswer {
            override fun invoke(
                block: Pointer?,
                settings: Pointer?,
            ) = guarded { events.settingsRead(ObjC.sendLong(settings, "authorizationStatus")) }
        }

    /** Takes the answers of `requestAuthorizationWithOptions:completionHandler:`. */
    val authorization = ObjC.globalBlock(authorizationAnswer)

    /** Takes the answers of `getNotificationSettingsWithCompletionHandler:`. */
    val settings = ObjC.globalBlock(settingsAnswer)

    init {
        loadUserNotifications()
    }

    private val cls: Pointer =
        ObjC.runtime("objc_allocateClassPair").invokePointer(arrayOf(ObjC.cls("NSObject"), CLASS_NAME, 0L))
            ?: error("The class $CLASS_NAME exists already")

    init {
        ObjC.runtime("objc_getProtocol").invokePointer(arrayOf("UNUserNotificationCenterDelegate"))?.let {
            ObjC.runtime("class_addProtocol").invoke(Byte::class.java, arrayOf(cls, it))
        }
        addMethod("userNotificationCenter:willPresentNotification:withCompletionHandler:", willPresent)
        addMethod("userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:", didReceive)
        ObjC.runtime("objc_registerClassPair").invokeVoid(arrayOf(cls))
    }

    /** The delegate, never released. */
    val instance: Pointer = ObjC.send(ObjC.send(cls, "alloc"), "init") ?: error("No $CLASS_NAME instance")

    private fun addMethod(
        selector: String,
        method: DelegateMethod,
    ) {
        ObjC.runtime("class_addMethod").invoke(Byte::class.java, arrayOf(cls, ObjC.sel(selector), method, METHOD_TYPES))
    }
}

/** Loads the framework, so that its protocol and classes are found. */
private fun loadUserNotifications() {
    NativeLibrary.getInstance("UserNotifications")
}

/**
 * [CenterNatives] over `UNUserNotificationCenter` through the Objective-C runtime (ADR 0221). [currentCenter] is asked
 * only from an app bundle.
 */
internal class UserNotifications(
    private val currentCenter: () -> Pointer? = {
        loadUserNotifications()
        ObjC.send(ObjC.cls("UNUserNotificationCenter"), "currentNotificationCenter")
    },
) : CenterNatives {
    @Volatile
    private var center: Pointer? = null

    override fun setUp(events: CenterEvents): Boolean =
        ObjC.withPool {
            val bundle = ObjC.send(ObjC.cls("NSBundle"), "mainBundle")
            val path = ObjC.string(ObjC.send(bundle, "bundlePath"))
            if (!isAppBundle(path, ObjC.string(ObjC.send(bundle, "bundleIdentifier")))) return@withPool false
            NotificationDelegate.events = events
            val found = currentCenter() ?: error("No notification center")
            ObjC.sendVoid(found, "setDelegate:", NotificationDelegate.instance)
            center = found
            true
        }

    override fun requestAuthorization() =
        ObjC.withPool {
            val block = NotificationDelegate.authorization.pointer
            ObjC.sendVoid(center, "requestAuthorizationWithOptions:completionHandler:", ALERT, block)
        }

    override fun readSettings() =
        ObjC.withPool {
            ObjC.sendVoid(
                center,
                "getNotificationSettingsWithCompletionHandler:",
                NotificationDelegate.settings.pointer,
            )
        }

    override fun post(
        identifier: String,
        title: String,
        message: String,
    ) = ObjC.withPool {
        val content = ObjC.send(ObjC.send(ObjC.cls("UNMutableNotificationContent"), "alloc"), "init")
        try {
            ObjC.sendVoid(content, "setTitle:", ObjC.nsString(title))
            ObjC.sendVoid(content, "setBody:", ObjC.nsString(message))
            val request =
                ObjC.send(
                    ObjC.cls("UNNotificationRequest"),
                    "requestWithIdentifier:content:trigger:",
                    ObjC.nsString(identifier),
                    content,
                    null,
                )
            ObjC.sendVoid(center, "addNotificationRequest:withCompletionHandler:", request, null)
        } finally {
            ObjC.sendVoid(content, "release")
        }
    }
}
