package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.markdown.editing.RecordingEditor
import dev.sluide.editors.markdown.editing.TextChange
import dev.sluide.editors.markdown.tables.Alignment
import dev.sluide.editors.markdown.tables.alignColumn
import dev.sluide.editors.markdown.tables.deleteColumn
import dev.sluide.editors.markdown.tables.deleteRow
import dev.sluide.editors.markdown.tables.formatTable
import dev.sluide.editors.markdown.tables.insertColumn
import dev.sluide.editors.markdown.tables.insertRow
import dev.sluide.editors.markdown.tables.sortByColumn
import dev.sluide.editors.markdown.tables.unmark
import javafx.scene.control.IndexRange
import javafx.scene.control.Menu
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Table submenu's model ([tableMenu]) and the menu items built from it ([tableMenuItems]). */
internal class TableMenuTest {
    /** The entries' labels, children indented, a disabled one with a leading `-`. */
    private fun outline(
        entry: TableMenuEntry,
        indent: String = "",
    ): List<String> =
        listOf(indent + (if (entry.enabled) "" else "-") + entry.label) +
            entry.children.flatMap { outline(it, "$indent  ") }

    private fun menu(
        marked: String,
        editable: Boolean = true,
    ): TableMenuEntry? {
        val (text, selection) = unmark(marked)
        return tableMenu(text, selection.end, editable)
    }

    private fun TableMenuEntry.all(): List<TableMenuEntry> = listOf(this) + children.flatMap { it.all() }

    /** The entry whose label starts with [label] (a disabled one's carries the reason after it). */
    private fun TableMenuEntry.find(label: String): TableMenuEntry = all().single { it.label.startsWith(label) }

    @Test
    fun `in a body cell every action is enabled`() {
        val entry = assertNotNull(menu("| a | b |\n|-|-|\n| 1‸ | 2 |"))

        assertEquals(
            listOf(
                "Table",
                "  Insert Row Above",
                "  Insert Row Below",
                "  Insert Column Left",
                "  Insert Column Right",
                "  Delete Row",
                "  Delete Column",
                "  Align Column",
                "    Left",
                "    Center",
                "    Right",
                "  Sort by Column",
                "    Ascending",
                "    Descending",
                "  Format Table",
            ),
            outline(entry),
        )
    }

    @Test
    fun `Delete Row is disabled on the header and the delimiter row, Delete Column on the only column`() {
        for (marked in listOf("| a‸ | b |\n|-|-|\n| 1 | 2 |", "| a | b |\n|-‸|-|\n| 1 | 2 |")) {
            val entry = assertNotNull(menu(marked))
            assertEquals(listOf("-Delete Row (header)"), outline(entry.find("Delete Row")), marked)
            assertEquals(listOf("Delete Column"), outline(entry.find("Delete Column")), marked)
        }
        val single = assertNotNull(menu("| a |\n|-|\n| 1‸ |"))
        assertEquals(listOf("-Delete Column (only column)"), outline(single.find("Delete Column")))
        assertEquals(listOf("Delete Row"), outline(single.find("Delete Row")))
    }

    @Test
    fun `outside a table there is no Table submenu, and while not editable it is disabled with the reason`() {
        assertNull(menu("text‸\n\n| a | b |\n|-|-|\n| 1 | 2 |"))
        val locked = assertNotNull(menu("| a‸ |\n|-|", editable = false))
        assertEquals(listOf("-Table (not editable)"), outline(locked))
        assertNull(menu("text‸", editable = false))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("actions")
    fun `each action makes the change of its table function at the caret`(
        label: String,
        keepsPlace: Boolean,
        expected: (String, Int) -> TextChange?,
    ) {
        // The caret after the `1` of its cell.
        val (text, selection) = unmark("| a | b |\n|-|-|\n| 2 | x |\n| 1‸ | y |")
        val caret = selection.end
        val change = assertNotNull(assertNotNull(tableMenu(text, caret, true)).find(label).change)

        val made = assertNotNull(change(text, caret))
        val function = assertNotNull(expected(text, caret))
        assertEquals(function.edits, made.edits)
        assertTrue(made.edits.isNotEmpty(), "the input is not formatted, so every action edits")
        // Where moving the caret is not the action's point, it keeps its place in its cell's text; else it goes where
        // the function puts it.
        val at = function.selection.start + 1
        assertEquals(if (keepsPlace) IndexRange(at, at) else function.selection, made.selection)
    }

    @Test
    fun `the items apply the entry's change to the editor's text at the menu's caret, or nothing outside a table`() {
        val editor = RecordingEditor().apply { text = "| a | b |\n|-|-|\n| 1 | 2 |" }
        // The caret in the second column, after `2`.
        val items = tableMenuItems(editor, EditorMenuTarget(line = 2, column = 7))
        val table = items.single() as Menu
        assertEquals("Table", table.text)
        assertEquals(
            listOf("Insert Row Above", "Insert Row Below", "Insert Column Left", "Insert Column Right"),
            table.items.take(4).map { it.text },
        )
        val sort = table.items.single { it.text == "Sort by Column" } as Menu
        assertEquals(listOf("Ascending", "Descending"), sort.items.map { it.text })

        table.items.single { it.text == "Insert Column Right" }.fire()

        val text = editor.text
        val made = editor.applied.map { (edits, selection) -> TextChange(edits, selection) }
        assertEquals(listOf(insertColumn(text, text.indexOf("2") + 1, left = false)), made)
        assertTrue(tableMenuItems(RecordingEditor().apply { this.text = "x" }, EditorMenuTarget(0, 1)).isEmpty())
    }

    @Test
    fun `an item whose table is gone when it fires changes nothing`() {
        val editor = RecordingEditor().apply { text = "| a | b |\n|-|-|\n| 1 | 2 |" }
        val table = tableMenuItems(editor, EditorMenuTarget(line = 2, column = 3)).single() as Menu
        editor.text = "no table"

        table.items.single { it.text == "Insert Row Below" }.fire()
        table.items.single { it.text == "Format Table" }.fire()

        assertTrue(editor.applied.isEmpty())
    }

    @Test
    fun `the items are disabled where the entries are`() {
        val editor = RecordingEditor().apply { text = "| a | b |\n|-|-|\n| 1 | 2 |" }
        val header = tableMenuItems(editor, EditorMenuTarget(line = 0, column = 3)).single() as Menu
        assertTrue(header.items.single { it.text == "Delete Row (header)" }.isDisable)
        assertFalse(header.items.single { it.text == "Delete Column" }.isDisable)

        val locked = RecordingEditor(canApplyEdits = false).apply { text = editor.text }
        val table = tableMenuItems(locked, EditorMenuTarget(line = 2, column = 3)).single() as Menu
        assertEquals("Table (not editable)", table.text)
        assertTrue(table.isDisable && table.items.isEmpty())
    }

    companion object {
        private fun action(
            label: String,
            keepsPlace: Boolean = false,
            expected: (String, Int) -> TextChange?,
        ) = Arguments.of(label, keepsPlace, expected)

        @JvmStatic
        fun actions(): Stream<Arguments> =
            Stream.of(
                action("Insert Row Above") { text, caret -> insertRow(text, caret, above = true) },
                action("Insert Row Below") { text, caret -> insertRow(text, caret, above = false) },
                action("Insert Column Left") { text, caret -> insertColumn(text, caret, left = true) },
                action("Insert Column Right") { text, caret -> insertColumn(text, caret, left = false) },
                action("Delete Row") { text, caret -> deleteRow(text, caret) },
                action("Delete Column") { text, caret -> deleteColumn(text, caret) },
                action("Left", keepsPlace = true) { text, caret -> alignColumn(text, caret, Alignment.LEFT) },
                action("Center", keepsPlace = true) { text, caret -> alignColumn(text, caret, Alignment.CENTER) },
                action("Right", keepsPlace = true) { text, caret -> alignColumn(text, caret, Alignment.RIGHT) },
                action("Ascending", keepsPlace = true) { text, caret -> sortByColumn(text, caret, descending = false) },
                action("Descending", keepsPlace = true) { text, caret -> sortByColumn(text, caret, descending = true) },
                action("Format Table", keepsPlace = true) { text, caret -> formatTable(text, caret) },
            )
    }
}
