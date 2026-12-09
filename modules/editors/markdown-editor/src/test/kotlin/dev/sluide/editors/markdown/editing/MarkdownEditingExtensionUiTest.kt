package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.fullNodes
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.parseMarked
import javafx.scene.Scene
import javafx.scene.control.IndexRange
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCodeCombination
import javafx.scene.layout.HBox
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What [MarkdownEditingExtension] adds to an editor that records it. Needs a display: it builds buttons. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownEditingExtensionUiTest {
    // Only the toolkit is needed: the toolbar's buttons cannot be created without it. Nothing is shown.
    @Start
    fun start(stage: Stage) {}

    private var clipboard: String? = null

    private fun extension(
        parts: MarkdownEditingParts = MarkdownEditingParts(),
        windows: Boolean = false,
    ) = MarkdownEditingExtension(parts, windows) { clipboard }

    private fun RecordingEditor.key(key: KeyCodeCombination) = keys.single { it.item.first == key }.item.third

    private fun editor(
        text: String,
        takesEdits: Boolean = true,
        canApplyEdits: Boolean = true,
    ) = RecordingEditor(canApplyEdits = canApplyEdits, takesEdits = takesEdits).also {
        val marked = parseMarked(text)
        it.text = marked.text
        it.selection = marked.selection
    }

    @Test
    fun `a Markdown editor gets the toolbar, the menu, the keys and the paste handler`() {
        val editor = editor("x‸")
        assertNotNull(extension().extend(editor))

        assertEquals(1, editor.toolbars.size)
        val group =
            editor.toolbars
                .single()
                .item
                .single() as ToolbarGroup
        assertEquals(4, group.fullNodes.size)
        assertTrue(group.fullNodes.all { it is HBox && "toolbar-subgroup" in it.styleClass })
        assertEquals(ToolbarGroup.Rank.EDITING, group.compactRank)
        assertEquals(1, editor.menus.size)
        assertEquals(16, editor.keys.size)
        assertTrue(editor.keys.none { it.item.second }, "no key is added first: popups' keys come before")
        assertEquals(1, editor.pastes.size)
    }

    /** A row alone in its menu, shown in a scene with its styles applied (a control has no size before). */
    private fun ownWidth(
        label: String,
        key: String,
    ): Double {
        val rows = mutableListOf<FormatRow>()
        val row = FormatRow(rows, Label(label), Label(key)).also { rows += it }
        Scene(row)
        row.applyCss()
        return row.prefWidth(-1.0)
    }

    @Test
    fun `a Format row is as wide as the widest row of its menu`() {
        WaitForAsyncUtils
            .asyncFx<Unit> {
                val shortOwn = ownWidth("a", "")
                val longOwn = ownWidth("a rather long label", "Shortcut+Alt+X")
                assertTrue(longOwn > shortOwn, "the rows differ")

                val rows = mutableListOf<FormatRow>()
                val short = FormatRow(rows, Label("a"), Label(""))
                val long = FormatRow(rows, Label("a rather long label"), Label("Shortcut+Alt+X"))
                rows += listOf(short, long)
                listOf(short, long).forEach {
                    Scene(it)
                    it.applyCss()
                    it.requestLayout() // a region caches its preferred width until a layout request
                }
                assertEquals(longOwn, short.prefWidth(-1.0), 0.01)
                assertEquals(longOwn, long.prefWidth(-1.0), 0.01)
            }.get()
    }

    @Test
    fun `files that are no Markdown, and a path without a file name, get nothing`() {
        listOf("/w/notes.txt", "/w/README", "/").forEach { path ->
            val editor = RecordingEditor(Path.of(path))
            assertNull(extension().extend(editor), path)
            assertTrue(
                editor.toolbars.isEmpty() && editor.keys.isEmpty() && editor.menus.isEmpty() && editor.pastes.isEmpty(),
                path,
            )
        }
        listOf("a.md", "B.MARKDOWN", "c.mdx").forEach { name ->
            assertNotNull(extension().extend(RecordingEditor(Path.of("/w/$name"))), name)
        }
    }

    @Test
    fun `the extension does not attach to confidential content`() {
        assertFalse(extension().attachesToConfidential)
    }

    @Test
    fun `closing the handle removes everything it added`() {
        val editor = editor("x‸")
        val handle = checkNotNull(extension().extend(editor))
        assertTrue(editor.menus.single()(EditorMenuTarget(0, 0)).isNotEmpty())

        handle.close()

        assertTrue(editor.toolbars.all { it.closed })
        assertTrue(editor.keys.all { it.closed })
        assertTrue(editor.pastes.all { it.closed })
        assertTrue(editor.menus.single()(EditorMenuTarget(0, 0)).isEmpty())
    }

    @Test
    fun `the default platform leaves the Shortcut+Alt keys out on Windows only`() {
        val editor = editor("x‸")
        MarkdownEditingExtension(clipboardText = { null }).extend(editor)

        val onWindows = System.getProperty("os.name").startsWith("Windows")
        assertEquals(if (onWindows) 7 else 16, editor.keys.size)
    }

    @Test
    fun `Windows binds seven keys`() {
        val editor = editor("x‸")
        extension(windows = true).extend(editor)

        assertEquals(7, editor.keys.size)
    }

    @Test
    fun `a key applies its change to the editor and is handled`() {
        val editor = editor("a ⟨w⟩")
        extension().extend(editor)

        assertTrue(editor.key(MarkdownKeys.BOLD)())

        val (edits, selection) = editor.applied.single()
        assertEquals("a **⟨w⟩**", applied(editor.text, TextChange(edits, selection)))
    }

    @Test
    fun `a key is not handled when the editor cannot be edited, even if it would take the edits`() {
        val editor = editor("a ⟨w⟩", canApplyEdits = false, takesEdits = true)
        extension().extend(editor)

        assertFalse(editor.key(MarkdownKeys.BOLD)())
        assertTrue(editor.applied.isEmpty())
    }

    @Test
    fun `a key is not handled when the editor refuses the edits`() {
        val editor = editor("a ⟨w⟩", canApplyEdits = true, takesEdits = false)
        extension().extend(editor)

        assertFalse(editor.key(MarkdownKeys.BOLD)())
    }

    @Test
    fun `the table keys of the parts come first on Enter`() {
        val change = TextChange(listOf(OffsetEdit(0, 0, "T")), IndexRange(1, 1))
        val keys =
            object : TableKeys {
                override fun enter(
                    text: String,
                    selection: IndexRange,
                ) = change

                override fun tab(
                    text: String,
                    selection: IndexRange,
                ) = null

                override fun shiftTab(
                    text: String,
                    selection: IndexRange,
                ) = null
            }
        val editor = editor("- a‸")
        extension(MarkdownEditingParts(tableKeys = keys)).extend(editor)

        assertTrue(editor.key(MarkdownKeys.ENTER)())
        assertEquals(listOf(OffsetEdit(0, 0, "T")), editor.applied.single().first)
    }

    @Test
    fun `a URL pasted over a selection becomes a link, and the editor pastes otherwise`() {
        clipboard = "https://example.org"
        val over = editor("see ⟨docs⟩")
        extension().extend(over)
        val handler = over.pastes.single().item
        assertTrue(handler.paste())
        assertEquals(1, over.applied.size)
        assertFalse(handler.canPasteWithoutText())

        val none = editor("see ‸docs")
        extension().extend(none)
        assertFalse(
            none.pastes
                .single()
                .item
                .paste(),
        )
        assertTrue(none.applied.isEmpty())
    }

    @Test
    fun `the menu adds the submenus and the items of the parts, asked each time`() {
        val extra = mutableListOf<String>()
        val parts =
            MarkdownEditingParts(
                extraMenuItems = { _, _ ->
                    extra += "asked"
                    listOf(MenuItem("Table"))
                },
            )
        val editor = editor("x‸")
        extension(parts).extend(editor)

        val items = editor.menus.single()(EditorMenuTarget(0, 0))

        assertEquals(listOf("Format", "Table"), items.map { it.text })
        assertTrue(items.first() is Menu)
        assertEquals(listOf("asked"), extra)
    }
}
