package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import javafx.scene.control.Menu
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The entries of the Table submenu ([tableMenu]); the items built from them are `AsciidocEditingUiTest`'s. */
class AsciidocTableMenuTest {
    private fun menu(
        marked: String,
        editable: Boolean = true,
    ): TableMenuEntry? {
        val (text, selection) = unmark(marked)
        return tableMenu(text, selection.end, editable)
    }

    /** The entries as an outline: label, `-` for a disabled one, children indented. */
    private fun TableMenuEntry.outline(indent: String = ""): List<String> =
        listOf(indent + label + if (enabled) "" else " -") + children.flatMap { it.outline("$indent  ") }

    @Test
    fun `the Table submenu lists the structural edits`() {
        val entry = assertNotNull(menu("[cols=\"2*\"]\n|===\n| a\n| b\n\n| c‸\n| d\n|==="))

        assertEquals(
            listOf(
                "Table",
                "  Insert Row Above",
                "  Insert Row Below",
                "  Insert Column Left",
                "  Insert Column Right",
                "  Delete Row",
                "  Delete Column",
                "  Sort by Column",
                "    Ascending",
                "    Descending",
                "  Format Table",
            ),
            entry.outline(),
        )
    }

    @Test
    fun `an edit the header or a lone row or column cannot take is disabled with its reason`() {
        val header = assertNotNull(menu("[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|==="))
        val lone = assertNotNull(menu("[cols=\"1*\"]\n|===\n| a‸\n|==="))

        assertEquals(
            listOf("Insert Row Above (header)", "Delete Row (header)"),
            header.children.filter { !it.enabled }.map { it.label },
        )
        assertEquals(
            listOf("Delete Row (only row)", "Delete Column (only column)"),
            lone.children.filter { !it.enabled }.map { it.label },
        )
    }

    @Test
    fun `a table with spans or an editor that cannot be edited gets one disabled entry`() {
        val spans = assertNotNull(menu("|===\n2+| a‸\n|==="))
        val locked = assertNotNull(menu("|===\n| a‸\n|===", editable = false))

        assertEquals(listOf("Table (cell spans) -"), spans.outline())
        assertEquals(listOf("Table (not editable) -"), locked.outline())
    }

    @Test
    fun `there is no submenu outside a table, in a nested one or on a fence`() {
        assertNull(menu("plain‸ text"))
        assertNull(menu("|===\na|\n!===\n! x‸\n!===\n|==="))
        assertNull(menu("|=‸==\n| a\n|==="))
    }

    @Test
    fun `an entry's change is the edit it names, at the caret`() {
        val (text, selection) = unmark("[cols=\"2*\"]\n|===\n| a\n| b‸\n|===")
        val entry = assertNotNull(tableMenu(text, selection.end, editable = true))
        val delete = entry.children.single { it.label == "Delete Column" }
        val sort =
            entry.children
                .single { it.label == "Sort by Column" }
                .children
                .single { it.label == "Descending" }

        assertTrue(delete.enabled && delete.children.isEmpty())
        assertEquals(
            deleteColumn(text, selection.end).appliedTo(text),
            delete.change?.invoke(text, selection.end).appliedTo(text),
        )
        assertEquals(
            sortByColumn(text, selection.end, descending = true).appliedTo(text),
            sort.change?.invoke(text, selection.end).appliedTo(text),
        )
    }

    @Test
    fun `only the header row's cells refuse a row above and a deletion`() {
        val body = assertNotNull(menu("[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c‸\n| d\n\n| e\n| f\n|==="))

        assertEquals(emptyList(), body.children.filter { !it.enabled }.map { it.label })
    }

    @Test
    fun `an item whose table is gone when it fires changes nothing`() {
        val editor = RecordingEditor().apply { text = "[cols=\"2*\"]\n|===\n| a\n| b\n|===" }
        val table = tableMenuItems(editor, EditorMenuTarget(line = 3, column = 3)).single() as Menu
        editor.text = "no table"

        table.items.single { it.text == "Insert Column Right" }.fire()

        assertEquals(emptyList(), editor.applied)
    }

    @Test
    fun `every leaf entry is the edit it names`() {
        val (text, selection) = unmark("[cols=\"2*\"]\n|===\n| a\n| b\n\n| c‸\n| d\n|===")
        val caret = selection.end
        val entry = assertNotNull(tableMenu(text, caret, editable = true))
        val leaves = entry.children.flatMap { it.children.ifEmpty { listOf(it) } }.associateBy { it.label }

        val expected =
            mapOf(
                "Insert Row Above" to insertRow(text, caret, above = true),
                "Insert Row Below" to insertRow(text, caret, above = false),
                "Insert Column Left" to insertColumn(text, caret, left = true),
                "Insert Column Right" to insertColumn(text, caret, left = false),
                "Delete Row" to deleteRow(text, caret),
                "Delete Column" to deleteColumn(text, caret),
                "Ascending" to sortByColumn(text, caret, descending = false),
                "Descending" to sortByColumn(text, caret, descending = true),
                "Format Table" to formatTable(text, caret),
            )
        assertEquals(expected.keys, leaves.keys)
        expected.forEach { (label, change) ->
            val made = leaves.getValue(label).change?.invoke(text, caret)
            assertEquals(assertNotNull(change).edits, assertNotNull(made, label).edits, label)
            assertEquals(change.selection, made.selection, label)
        }
    }

    @Test
    fun `the items apply the entry's change to the editor's text at the menu's caret, or nothing outside a table`() {
        val editor = RecordingEditor().apply { text = "[cols=\"2*\"]\n|===\n| a\n| b\n|===" }
        // The caret in the last cell, behind `b`.
        val items = tableMenuItems(editor, EditorMenuTarget(line = 3, column = 3))
        val table = items.single() as Menu
        assertEquals("Table", table.text)
        assertEquals(
            listOf("Insert Row Above", "Insert Row Below", "Insert Column Left", "Insert Column Right"),
            table.items.take(4).map { it.text },
        )
        assertEquals(
            listOf("Ascending", "Descending"),
            (
                table.items.single {
                    it.text == "Sort by Column"
                } as Menu
            ).items.map { it.text },
        )
        assertEquals(listOf("Delete Row (only row)"), table.items.filter { it.isDisable }.map { it.text })

        table.items.single { it.text == "Insert Column Right" }.fire()

        val text = editor.text
        val made = editor.applied.map { (edits, selection) -> TextChange(edits, selection) }
        assertEquals(listOf(insertColumn(text, text.indexOf("b") + 1, left = false)), made)
        assertTrue(tableMenuItems(RecordingEditor().apply { this.text = "x" }, EditorMenuTarget(0, 1)).isEmpty())
    }
}
