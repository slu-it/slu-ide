package dev.sluide.editors.core.code

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The order in which a code editor asks its paste and drop handlers ([Handlers]) and its key bindings ([KeyBindings]);
 * how the presses reach them is `ExtensibleCodeEditorApiUiTest`'s.
 */
class EditorHandlersTest {
    private val asked = mutableListOf<String>()
    private val failures = mutableListOf<String>()

    private val handlers = Handlers<String> { handler, e -> failures += "$handler: ${e.message}" }

    @Test
    fun `handlers are asked in the order added until one handles, each handle removing its own`() {
        assertTrue(handlers.isEmpty)
        handlers.add("a")
        val second = handlers.add("b")
        handlers.add("b")
        handlers.add("c")
        assertFalse(handlers.isEmpty)

        assertTrue(
            handlers.handledBy {
                asked += it
                it == "c"
            },
        )
        assertEquals(listOf("a", "b", "b", "c"), asked)

        second.close()
        second.close()
        asked.clear()
        assertFalse(
            handlers.handledBy {
                asked += it
                false
            },
        )
        assertEquals(listOf("a", "b", "c"), asked, "one b removed; closing twice is harmless")
    }

    @Test
    fun `a handler that throws is logged and counts as not handling, one added while asking waits for the next time`() {
        handlers.add("broken")
        handlers.add("late")

        val handled =
            handlers.handledBy {
                asked += it
                if (it == "broken") {
                    handlers.add("new")
                    error("boom")
                }
                false
            }

        assertFalse(handled)
        assertEquals(listOf("broken", "late"), asked)
        assertEquals(listOf("broken: boom"), failures)
    }

    @Test
    fun `the last handle closed leaves the handlers empty`() {
        val only = handlers.add("a")

        only.close()

        assertTrue(handlers.isEmpty)
        assertFalse(handlers.handledBy { true })
    }

    private val enter = KeyCodeCombination(KeyCode.ENTER)
    private val tab = KeyCodeCombination(KeyCode.TAB)
    private val bindings = KeyBindings { keys, e -> failures += "${keys.name}: ${e.message}" }

    /** Adds a binding named [name] for [keys] that records being asked and handles the press if [handles]. */
    private fun bind(
        name: String,
        keys: KeyCombination,
        first: Boolean,
        handles: Boolean,
    ) = bindings.add(keys, first) {
        asked += name
        handles
    }

    @Test
    fun `first bindings come before the others whenever they were added, each group in the order added`() {
        bind("list enter", enter, first = false, handles = false)
        bind("table enter", enter, first = false, handles = true)
        bind("popup tab", tab, first = true, handles = true)
        bind("popup enter", enter, first = true, handles = false)
        bind("completion enter", enter, first = true, handles = false)

        assertTrue(bindings.handle { it == enter })

        assertEquals(listOf("popup enter", "completion enter", "list enter", "table enter"), asked)
    }

    @Test
    fun `a first binding that handles the press keeps it from the others`() {
        bind("list enter", enter, first = false, handles = true)
        val popup = bind("popup enter", enter, first = true, handles = true)

        assertTrue(bindings.handle { it == enter })
        assertEquals(listOf("popup enter"), asked)

        popup.close()
        asked.clear()
        assertTrue(bindings.handle { it == enter })
        assertEquals(listOf("list enter"), asked, "removed")
    }

    @Test
    fun `no binding for the keys, or none handling them, leaves the press to the editor`() {
        bind("popup tab", tab, first = true, handles = true)
        bind("list enter", enter, first = false, handles = false)

        assertFalse(bindings.handle { it == KeyCodeCombination(KeyCode.ESCAPE) })
        assertFalse(bindings.handle { it == enter })
        assertEquals(listOf("list enter"), asked)
    }

    @Test
    fun `a binding that throws is logged and counts as not handled`() {
        bindings.add(enter, first = true) { error("broken") }
        bindings.add(tab, first = false) { error("also broken") }
        bindings.add(enter, first = false) { error("broken too") }
        bind("list enter", enter, first = false, handles = true)

        assertTrue(bindings.handle { it == enter })

        assertEquals(listOf("list enter"), asked)
        assertEquals(listOf("Enter: broken", "Enter: broken too"), failures, "each logged with its keys")
    }
}
