package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.COPY_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.GO_TO_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.KeyPathTarget
import javafx.scene.Group
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * What the copy key and the context menu's items do for an editor's key paths: the decision (fresh, no place, a
 * disabled copy, a stale index run at once and then acted on, a changed text), the items' labels and states, and a
 * click's clipboard and note. The clipboard and the note are fakes; the indexing and the delays are run by hand.
 */
class KeyPathActionsTest {
    private val editor = FakeCodeEditor(Path.of("/p/a.json"), "ab\ncd")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val delays = mutableListOf<() -> Unit>()
    private val copied = mutableListOf<String>()
    private val notes = mutableListOf<Pair<Int, String>>()
    private var goneTo = 0

    /** An index whose place at an offset has the copies `<offset>` (jq) and `p<offset>`; none at offset 4. */
    private class Lookup(
        private val reasonAtRoot: Boolean,
    ) : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace? =
            when (offset) {
                4 -> {
                    null
                }

                0 -> {
                    val reason = if (reasonAtRoot) "at the root" else null
                    KeyPathPlace(null, emptyList(), listOf(KeyPathCopy("jq / yq", null, reason)), null)
                }

                else -> {
                    KeyPathPlace(
                        null,
                        emptyList(),
                        listOf(KeyPathCopy("jq / yq", ".$offset"), KeyPathCopy("Pointer", "/$offset")),
                        null,
                    )
                }
            }

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    private var failing = false
    private val source = KeyPathSource { _, _, _ -> if (failing) null else Lookup(true) }

    private val keyPaths =
        KeyPathEditor(
            editor,
            "JSON",
            source,
            tasks::addLast,
            dispatched::addLast,
            { _: Duration, action: () -> Unit ->
                delays += action
                AutoCloseable { delays -= action }
            },
            { _, _ -> },
        ) {}

    /** The status menus shown: the texts of their items and the screen point. */
    private val menus = mutableListOf<Triple<List<String>, Double, Double>>()

    private val actions =
        KeyPathActions(
            editor,
            keyPaths,
            { copied += it },
            { at, text -> notes += at to text },
            { _, items, x, y -> menus += Triple(items.map { it.text }, x, y) },
            { goneTo++ },
        )

    init {
        editor.popupOwner = Group()
    }

    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    private fun copySubmenu(): Menu = actions.menuItems().first() as Menu

    @Test
    fun `the key copies the first notation and notes it at the caret`() {
        settle()
        editor.caret = 2

        actions.copyDefault()

        assertEquals(listOf(".2"), copied)
        assertEquals(listOf(2 to "Copied .2"), notes)
    }

    @Test
    fun `the key with no value at the caret copies nothing and says so`() {
        settle()
        editor.caret = 4

        actions.copyDefault()

        assertEquals(emptyList(), copied)
        assertEquals(listOf(4 to "No value at the caret"), notes)
    }

    @Test
    fun `the key on a fresh index that failed says no value, not that the text changed`() {
        failing = true
        settle()
        editor.caret = 2

        actions.copyDefault()

        assertEquals(listOf(2 to "No value at the caret"), notes)
    }

    @Test
    fun `the key at the root says why it copies nothing`() {
        settle()
        editor.caret = 0

        actions.copyDefault()

        assertEquals(emptyList(), copied)
        assertEquals(listOf(0 to "At the root"), notes)
    }

    @Test
    fun `the key on a stale index runs it at once and copies for the caret of that time`() {
        settle()
        editor.edit(0, 0, "x")
        assertFalse(keyPaths.runner.fresh)
        editor.caret = 3

        actions.copyDefault()
        assertEquals(emptyList(), notes, "nothing before the index arrives")
        editor.caret = 2
        settle()

        assertEquals(listOf(".3"), copied, "the caret as of the key press, not as of the arrival")
        assertEquals(listOf(3 to "Copied .3"), notes)
    }

    @Test
    fun `the key on a stale index whose text changes again says to try again, and so does a failed run`() {
        settle()
        editor.edit(0, 0, "x")
        editor.caret = 3
        actions.copyDefault()
        editor.edit(0, 0, "y")
        settle()
        assertEquals(listOf(3 to "The text changed. Try again."), notes)

        failing = true
        editor.edit(0, 0, "z")
        actions.copyDefault()
        settle()
        assertEquals(emptyList(), copied)
        assertEquals(TEXT_CHANGED, notes.last().second, "a failed run says so too")
        assertEquals(2, notes.size)
    }

    @Test
    fun `the status menu on a fresh index shows the copy items at the point at once`() {
        settle()
        editor.caret = 2

        actions.statusMenu(10.0, 20.0)

        assertEquals(listOf(Triple(listOf("jq / yq   .2", "Pointer   /2"), 10.0, 20.0)), menus)
    }

    @Test
    fun `the status menu on a stale index waits for the run and shows the items of the caret as asked`() {
        settle()
        editor.edit(0, 0, "x")
        editor.caret = 3

        actions.statusMenu(10.0, 20.0)
        assertEquals(emptyList(), menus, "nothing before the index arrives")
        editor.caret = 2
        settle()

        assertEquals(listOf(Triple(listOf("jq / yq   .3", "Pointer   /3"), 10.0, 20.0)), menus)
        assertEquals(emptyList(), notes)
    }

    @Test
    fun `the status menu on a stale index whose text changes again shows no menu and says to try again`() {
        settle()
        editor.edit(0, 0, "x")
        editor.caret = 3
        actions.statusMenu(10.0, 20.0)

        editor.edit(0, 0, "y")
        settle()

        assertEquals(emptyList(), menus)
        assertEquals(listOf(TEXT_CHANGED), notes.map { it.second })
    }

    @Test
    fun `the status menu without a text area to hang on shows nothing`() {
        settle()
        editor.popupOwner = null
        editor.caret = 2

        actions.statusMenu(10.0, 20.0)
        editor.edit(0, 0, "x")
        actions.statusMenu(10.0, 20.0)
        settle()

        assertEquals(emptyList(), menus)
        assertEquals(emptyList(), notes)
    }

    @Test
    fun `the context menu has the Copy submenu named after the format and the Go to item with its keys shown`() {
        settle()
        editor.caret = 2

        val items = actions.menuItems()

        assertEquals(2, items.size)
        assertEquals("Copy JSON Path", (items[0] as Menu).text)
        assertEquals("Go to JSON Path…", items[1].text)
        assertEquals(GO_TO_KEY_PATH_KEYS, items[1].accelerator)
        items[1].fire()
        assertEquals(1, goneTo)
    }

    @Test
    fun `the Copy submenu lists each notation with its text, the first showing the copy key, and a click copies`() {
        settle()
        editor.caret = 2

        val items = copySubmenu().items

        assertEquals(listOf("jq / yq   .2", "Pointer   /2"), items.map { it.text })
        assertEquals(listOf(false, false), items.map { it.isDisable })
        assertEquals(COPY_KEY_PATH_KEYS, items[0].accelerator)
        assertNull(items[1].accelerator)
        items[1].fire()
        assertEquals(listOf("/2"), copied)
        assertEquals(listOf(2 to "Copied /2"), notes)
    }

    @Test
    fun `the Copy submenu explains itself while stale, with no value and at the root, all disabled`() {
        settle()
        editor.caret = 4
        assertEquals(listOf("(no value at the caret)"), copySubmenu().items.map(MenuItem::getText))
        editor.caret = 0
        val atRoot = copySubmenu().items.single()
        assertEquals("jq / yq (at the root)", atRoot.text)
        assertTrue(atRoot.isDisable)

        editor.edit(0, 0, "x")
        val stale = copySubmenu().items.single()
        assertEquals("(checking…)", stale.text)
        assertTrue(stale.isDisable)
    }
}
