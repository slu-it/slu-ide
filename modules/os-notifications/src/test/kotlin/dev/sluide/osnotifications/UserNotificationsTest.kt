package dev.sluide.osnotifications

import com.sun.jna.Callback
import com.sun.jna.Pointer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.lang.ref.Reference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** `void (^)(id obj, NSUInteger idx, BOOL *stop)`. */
internal interface EnumerationBlock : Callback {
    fun invoke(
        block: Pointer?,
        item: Pointer?,
        index: Long,
        stop: Pointer?,
    )
}

/** `void (^)(UNNotificationPresentationOptions options)`. */
internal interface PresentationBlock : Callback {
    fun invoke(
        block: Pointer?,
        options: Long,
    )
}

/** `void (^)(void)`. */
internal interface VoidBlock : Callback {
    fun invoke(block: Pointer?)
}

/**
 * The Objective-C side of the macOS backend, on macOS only (CI's macOS job). Needs neither an app bundle nor the
 * permission: nothing here asks for the notification center. What needs both (the set-up past the bundle check,
 * asking, reading the settings and posting) is checked by hand in `Thoreau.app`.
 */
@EnabledOnOs(OS.MAC)
class UserNotificationsTest {
    /** Records what the delegate and the blocks tell. */
    private class RecordedEvents : CenterEvents {
        val answers = mutableListOf<Pair<Boolean, String?>>()
        val statuses = mutableListOf<Long>()
        val clicks = mutableListOf<String>()

        override fun answered(
            granted: Boolean,
            refusal: String?,
        ) {
            answers += granted to refusal
        }

        override fun settingsRead(status: Long) {
            statuses += status
        }

        override fun clicked(identifier: String) {
            clicks += identifier
        }
    }

    private val events = RecordedEvents().also { NotificationDelegate.events = it }

    @AfterEach
    fun forget() {
        NotificationDelegate.events = RecordedEvents()
    }

    @Test
    fun `a text goes into an NSString and comes out as it was`() {
        val text = "Thoreau: ä ✓ 🎉 \"<b>\" \\074"

        assertEquals(text, ObjC.withPool { ObjC.string(ObjC.nsString(text)) })
    }

    @Test
    fun `a global block of ours is called by Foundation`() {
        val seen = mutableListOf<Pair<String?, Long>>()
        val block =
            ObjC.globalBlock(
                object : EnumerationBlock {
                    override fun invoke(
                        block: Pointer?,
                        item: Pointer?,
                        index: Long,
                        stop: Pointer?,
                    ) {
                        seen += ObjC.string(item) to index
                    }
                },
            )

        ObjC.withPool {
            val array = ObjC.send(ObjC.cls("NSMutableArray"), "array")
            ObjC.sendVoid(array, "addObject:", ObjC.nsString("a"))
            ObjC.sendVoid(array, "addObject:", ObjC.nsString("b"))
            ObjC.sendVoid(array, "enumerateObjectsUsingBlock:", block.pointer)
        }
        Reference.reachabilityFence(block)

        assertEquals(listOf<Pair<String?, Long>>("a" to 0L, "b" to 1L), seen)
    }

    @Test
    fun `a global block of ours is one to the runtime, which copies it as it is`() {
        val block =
            ObjC.globalBlock(
                object : VoidBlock {
                    override fun invoke(block: Pointer?) = Unit
                },
            )

        val className = ObjC.runtime("object_getClassName").invokePointer(arrayOf(block.pointer)).getString(0)
        val copy = ObjC.send(block.pointer, "copy")
        Reference.reachabilityFence(block)

        assertEquals("__NSGlobalBlock__", className)
        assertEquals(block.pointer, copy)
    }

    @Test
    fun `the delegate shows a notification as a banner and in the list while Thoreau is active`() {
        val received = mutableListOf<Long>()
        val handler =
            ObjC.globalBlock(
                object : PresentationBlock {
                    override fun invoke(
                        block: Pointer?,
                        options: Long,
                    ) {
                        received += options
                    }
                },
            )

        ObjC.sendVoid(
            NotificationDelegate.instance,
            "userNotificationCenter:willPresentNotification:withCompletionHandler:",
            null,
            null,
            handler.pointer,
        )
        Reference.reachabilityFence(handler)

        assertEquals(listOf(24L), received)
    }

    @Test
    fun `a response without a notification clicks nothing and completes once`() {
        var completed = 0
        val handler =
            ObjC.globalBlock(
                object : VoidBlock {
                    override fun invoke(block: Pointer?) {
                        completed++
                    }
                },
            )

        ObjC.sendVoid(
            NotificationDelegate.instance,
            "userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:",
            null,
            null,
            handler.pointer,
        )
        Reference.reachabilityFence(handler)

        assertEquals(1, completed)
        assertEquals(emptyList(), events.clicks)
    }

    @Test
    fun `the authorization block passes on a grant, and a refusal with its error's domain and code`() {
        ObjC.withPool {
            callBlock(NotificationDelegate.authorization.pointer, 1.toByte(), null)
            val error =
                ObjC.send(
                    ObjC.cls("NSError"),
                    "errorWithDomain:code:userInfo:",
                    ObjC.nsString("UNErrorDomain"),
                    1L,
                    null,
                )
            callBlock(NotificationDelegate.authorization.pointer, 0.toByte(), error)
        }

        assertEquals(listOf<Pair<Boolean, String?>>(true to null, false to "UNErrorDomain 1"), events.answers)
    }

    @Test
    fun `the settings block passes on the stored status`() {
        // Nil settings: messaging nil answers 0, UNAuthorizationStatusNotDetermined.
        callBlock(NotificationDelegate.settings.pointer, null)

        assertEquals(listOf(0L), events.statuses)
    }

    @Test
    fun `the test JVM has no app bundle, so the center is never asked for`() {
        var asked = 0
        val natives =
            UserNotifications(currentCenter = {
                asked++
                null
            })

        assertFalse(natives.setUp(RecordedEvents()))
        assertEquals(0, asked)
    }
}
