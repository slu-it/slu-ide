package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.PreviewTexts
import dev.sluide.editors.intelligence.FIND_USAGES_KEYS
import dev.sluide.editors.intelligence.GO_TO_DEFINITION_KEYS
import dev.sluide.editors.intelligence.ManualDelays
import dev.sluide.editors.intelligence.OverlayEditor
import dev.sluide.editors.intelligence.RENAME_KEYS
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.navigation.FakeTargetView
import dev.sluide.editors.intelligence.navigation.OCCURRENCE_CSS
import dev.sluide.editors.intelligence.navigation.OCCURRENCE_LAYER
import dev.sluide.editors.intelligence.rename.FakeRenameView
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a symbol source gives an editor, wired: the keys, the context menu's items at the right-click, the list hidden
 * by an edit, the occurrences, a rename of the file, the Navigate menu's handle and closing. The source answers at once
 * on the test's thread unless a test queues its work; the flows are `SourceNavigationTest`'s and `SourceRenameTest`'s.
 */
class SymbolSourceFeatureTest {
    private val file = Path.of("/p/a.yml")
    private val editor = OverlayEditor(file, "a: &x 1\nb: *x\nc: *x\n")
    private val source = FakeSymbolSource()
    private val view = FakeTargetView()
    private val renameView = FakeRenameView()
    private val delays = ManualDelays()

    /** The source's work, run at once unless [queued]. */
    private val tasks = ArrayDeque<Runnable>()
    private var queued = false
    private val records = mutableListOf<Pair<SourcePosition, SourcePosition>>()
    private val feature =
        SymbolSourceFeature(
            executor = { if (queued) tasks.addLast(it) else it.run() },
            dispatch = Runnable::run,
            schedule = delays::schedule,
            targets = { _, _ -> view },
            renames = { renameView },
        )
    private val attached =
        feature.attach(editor, source, { from, to -> records += from to to }, PreviewTexts { _, done -> done(null) })

    /** The anchor at 4 with its aliases at 12 and 18. */
    private val anchor =
        FakeSymbolSource.DEFINITION.copy(usages = listOf(SourceRange(12, 13), SourceRange(18, 19)))

    @Test
    fun `Shortcut+B at the caret goes to the definition, recorded, and the key is taken`() {
        editor.caret = 12
        assertEquals(true, editor.keyActions[GO_TO_DEFINITION_KEYS]?.invoke())
        assertEquals(listOf(4), editor.caretMoves)
        assertEquals(1, records.size)
    }

    @Test
    fun `Alt+F7 at the caret lists the usages, the key is taken, and taking a usage jumps there, recorded`() {
        source.answer = { if (it == 4) anchor else null }
        editor.caret = 4
        assertEquals(true, editor.keyActions[FIND_USAGES_KEYS]?.invoke())
        assertEquals(2, view.items.size)

        view.choose(1)
        assertEquals(listOf(18), editor.caretMoves)
        assertEquals(SourcePosition(file, 0, 4) to SourcePosition(file, 2, 4), records.single())
    }

    @Test
    fun `Shift+F6 at the caret opens the rename field at the name, and the key is taken`() {
        editor.caret = 13
        assertEquals(true, editor.keyActions[RENAME_KEYS]?.invoke())
        assertEquals(12 until 13 to "x", renameView.asked)
    }

    @Test
    fun `the context menu's items act at the right-click's place and show the keys`() {
        source.answer = { if (it == 4) anchor else FakeSymbolSource.ALIAS.takeIf { _ -> it == 12 } }
        val items = attached.menuItems(12)
        assertEquals(listOf("Go to Definition", "Find Usages", "Rename…"), items.map { it.text })
        assertEquals(listOf(GO_TO_DEFINITION_KEYS, FIND_USAGES_KEYS, RENAME_KEYS), items.map { it.accelerator })
        assertTrue(items.none { it.isDisable })
        assertEquals(emptyList(), attached.menuItems(), "the items need the place")

        items[0].fire()
        assertEquals(listOf(4), editor.caretMoves)
        attached.menuItems(4).getOrNull(1)?.fire()
        assertEquals(2, view.items.size)
        attached.menuItems(4).getOrNull(2)?.fire()
        assertEquals(4 until 5 to "x", renameView.asked)
    }

    @Test
    fun `in a read-only editor Rename is disabled with the reason, the others are not`() {
        editor.editable = false
        val items = attached.menuItems(12)
        assertEquals(listOf("Go to Definition", "Find Usages", "Rename… (read-only)"), items.map { it.text })
        assertEquals(listOf(false, false, true), items.map { it.isDisable })
    }

    @Test
    fun `an edit hides the list of places, which are of the text before`() {
        source.answer = { if (it == 4) anchor else null }
        attached.menuItems(4).getOrNull(1)?.fire()
        assertTrue(view.isShowing)

        editor.edit(0, 0, " ")
        assertFalse(view.isShowing)
    }

    @Test
    fun `the caret resting on a name highlights its occurrences with the occurrences' stylesheet`() {
        assertTrue(OCCURRENCE_CSS in editor.stylesheets)
        editor.moveCaret(13)
        delays.takeAll().forEach { it() }
        assertEquals(listOf(4, 12), editor.layers[OCCURRENCE_LAYER]?.map { it.start })

        editor.moveCaret(10)
        assertEquals(emptyList(), editor.layers[OCCURRENCE_LAYER])
    }

    @Test
    fun `an edit asks for the occurrences at the caret again after the delay`() {
        editor.moveCaret(13)
        delays.takeAll().forEach { it() }
        editor.edit(0, 0, "")
        assertEquals(1, delays.count, "asked again later")
        delays.takeAll().forEach { it() }
        assertEquals(listOf(12, 12), source.asked.map { it.offset }, "at the caret's word both times")
    }

    @Test
    fun `a rename of the file drops the answer on its way, not one asked after it`() {
        queued = true
        editor.caret = 12
        editor.keyActions[GO_TO_DEFINITION_KEYS]?.invoke()
        attached.fileChanged()
        tasks.removeFirstOrNull()?.run()
        assertEquals(emptyList(), editor.caretMoves, "the answer for the old name is dropped")

        editor.keyActions[GO_TO_DEFINITION_KEYS]?.invoke()
        while (tasks.isNotEmpty()) tasks.removeFirst().run()
        assertEquals(listOf(4), editor.caretMoves, "the answer asked for the new name jumps")
    }

    @Test
    fun `the Navigate menu finds the editor while it has the focus, until the handle is closed`() {
        var focused = true
        feature.navigations.isFocused = { focused }
        editor.caret = 12
        assertNull(feature.navigations.blocker())
        assertEquals(listOf(editor), feature.navigations.editors.toList())
        assertTrue(feature.navigations.goToDefinition())
        assertEquals(listOf(4), editor.caretMoves)

        focused = false
        assertEquals("no code editor focused", feature.navigations.blocker())
        assertFalse(feature.navigations.goToDefinition())

        focused = true
        attached.close()
        assertEquals("no code editor focused", feature.navigations.blocker())
        assertEquals(emptyList(), feature.navigations.editors.toList())
    }

    @Test
    fun `closing frees the keys, the stylesheets and the listeners, hides the list and closes the rename field`() {
        val before = editor.stylesheets.size
        source.answer = { if (it == 4) anchor else FakeSymbolSource.ALIAS.takeIf { _ -> it == 12 } }
        attached.menuItems(4).getOrNull(1)?.fire()
        editor.moveCaret(13)
        delays.takeAll().forEach { it() }
        assertEquals(2, editor.layers[OCCURRENCE_LAYER]?.size)

        attached.close()
        assertEquals(emptyList(), editor.keyBindings)
        assertEquals(0, editor.subscribed)
        assertEquals(before - 2, editor.stylesheets.size, "the link's and the occurrences' stylesheets")
        assertFalse(view.isShowing)
        assertTrue(renameView.closed)
        assertEquals(emptyList(), editor.layers[OCCURRENCE_LAYER], "the occurrences cleared")
        editor.moveCaret(4)
        assertEquals(0, delays.count, "the caret no longer followed")
    }
}
