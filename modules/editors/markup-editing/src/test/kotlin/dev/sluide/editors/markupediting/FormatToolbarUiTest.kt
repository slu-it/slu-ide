package dev.sluide.editors.markupediting

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.compactNodes
import dev.sluide.editors.core.fullNodes
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.CustomMenuItem
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuButton
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.kordamp.ikonli.materialdesign2.MaterialDesignF
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The [FormatToolbar] built from specs, the part of the Markdown and AsciiDoc toolbars that both share (ADR 0207,
 * 0212): the full form's subgroups, the Format dropdown with its section submenu, the shown keys, the disabled state
 * and the visibility. What each format's specs do is its own module's. Needs a display: buttons, tooltips and menu rows
 * exist only as JavaFX controls, and the rows' common width is a layout.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FormatToolbarUiTest {
    /** A code view stand-in whose editable and text-shown state the test flips. */
    private class Editor(
        base: ExtensibleCodeEditor = RecordingEditor(),
    ) : ExtensibleCodeEditor by base {
        val editable = SimpleBooleanProperty(true)
        val shown = SimpleBooleanProperty(true)

        override val editableProperty: ObservableValue<Boolean> get() = editable
        override val textShownProperty: ObservableValue<Boolean> get() = shown
    }

    private val bold = KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN)
    private val altKey = KeyCodeCombination(KeyCode.DIGIT1, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)
    private val ran = mutableListOf<String>()
    private val anchors = mutableListOf<Node>()

    private fun spec(
        id: String,
        label: String,
        key: KeyCodeCombination? = null,
        shown: Boolean = true,
    ) = ToolbarSpec(id, MaterialDesignF.FORMAT_BOLD, label, key, shown) { anchor ->
        ran += id
        anchors += anchor
    }

    private fun toolbar(
        editor: Editor = Editor(),
        windows: Boolean = false,
        inserts: List<ToolbarSpec> = listOf(spec("img", "Image"), spec("tbl", "Table", shown = false)),
    ) = FormatToolbar(
        editor,
        windows,
        "test-group",
        "test-format",
        MaterialDesignF.FORMAT_BOLD,
        SectionSpec(
            "test-section",
            "Section",
            MaterialDesignF.FORMAT_HEADER_1,
            listOf(
                SectionEntry("Level 1", altKey) { ran += "level1" },
                SectionEntry("Paragraph", null) { ran += "para" },
            ),
            altKey,
            "1…5, 0",
        ),
        listOf(spec("b", "Bold", bold), spec("i", "Italic")),
        listOf(spec("l", "List")),
        inserts,
    )

    private fun FxRobot.onFx(block: () -> Unit) = interact(block)

    private fun ToolbarGroup.buttons() = fullNodes.flatMap { (it as HBox).children }

    private fun CustomMenuItem.keyText() = ((content as HBox).children.last() as Label).text

    @Test
    fun `the group is one editing item with four subgroups and a Format dropdown for the compact form`(robot: FxRobot) {
        robot.onFx {
            val toolbar = toolbar()
            val group = toolbar.group

            assertEquals(ToolbarGroup.Rank.EDITING, group.compactRank)
            assertTrue("test-group" in group.styleClass)
            assertEquals(listOf(toolbar.formatButton), group.compactNodes)
            assertEquals(4, group.fullNodes.size)
            assertEquals(listOf("b", "i"), (group.fullNodes[0] as HBox).children.map { it.id })
            assertEquals(listOf("test-section"), (group.fullNodes[1] as HBox).children.map { it.id })
            assertEquals(listOf("l"), (group.fullNodes[2] as HBox).children.map { it.id })
            assertEquals(listOf("img", "tbl"), (group.fullNodes[3] as HBox).children.map { it.id })
            assertEquals("test-format", toolbar.formatButton.id)
            assertEquals("Format", toolbar.formatButton.text)
            assertFalse(toolbar.formatButton.isFocusTraversable)
        }
    }

    @Test
    fun `a button has its label, a tooltip with its key, no focus and runs its action from itself`(robot: FxRobot) {
        robot.onFx {
            val group = toolbar().group
            val boldButton = group.buttons().filterIsInstance<Button>().first { it.id == "b" }
            val italic = group.buttons().filterIsInstance<Button>().first { it.id == "i" }

            assertEquals("Bold", boldButton.accessibleText)
            assertEquals("Bold (${bold.displayText})", boldButton.tooltip.text)
            assertEquals("Italic", italic.tooltip.text)
            assertFalse(boldButton.isFocusTraversable)
            boldButton.fire()
            assertEquals(listOf("b"), ran)
            assertSame(boldButton, anchors.single())
        }
    }

    @Test
    fun `a key with Alt is not shown on Windows`(robot: FxRobot) {
        robot.onFx {
            val onWindows = toolbar(windows = true)
            val section = onWindows.group.fullNodes[1].let { (it as HBox).children.single() as MenuButton }
            assertEquals("Section", section.tooltip.text)
            val plain = toolbar(windows = false)
            val shownSection = plain.group.fullNodes[1].let { (it as HBox).children.single() as MenuButton }
            assertEquals("Section (${altKey.displayText.dropLast(1)}1…5, 0)", shownSection.tooltip.text)
            val rows =
                onWindows.formatButton.items
                    .filterIsInstance<Menu>()
                    .single()
                    .items
                    .filterIsInstance<CustomMenuItem>()
            assertEquals("", rows[0].keyText().orEmpty())
        }
    }

    @Test
    fun `an insert whose spec is not shown is neither visible nor managed, in the buttons and in the menu`(
        robot: FxRobot,
    ) {
        robot.onFx {
            val toolbar = toolbar()
            val table =
                toolbar.group
                    .buttons()
                    .filterIsInstance<Button>()
                    .first { it.id == "tbl" }
            val image =
                toolbar.group
                    .buttons()
                    .filterIsInstance<Button>()
                    .first { it.id == "img" }

            assertFalse(table.isVisible)
            assertFalse(table.isManaged)
            assertTrue(image.isVisible)
            assertTrue(image.isManaged)
            assertSame(table, toolbar.lastInsertButton)
            val items = toolbar.formatButton.items.filterIsInstance<CustomMenuItem>()
            assertFalse(items.first { it.text == "Table" }.isVisible)
            assertTrue(items.first { it.text == "Image" }.isVisible)
        }
    }

    @Test
    fun `buttons and menus are disabled while the editor cannot be edited`(robot: FxRobot) {
        robot.onFx {
            val editor = Editor()
            val toolbar = toolbar(editor)
            val section = toolbar.group.fullNodes[1].let { (it as HBox).children.single() as MenuButton }
            val buttons = toolbar.group.buttons().filterIsInstance<Button>()
            val everything = buttons + section + toolbar.formatButton

            assertTrue(everything.none { it.isDisable })
            editor.editable.value = false
            assertTrue(everything.all { it.isDisable })
            editor.editable.value = true
            assertTrue(everything.none { it.isDisable })
        }
    }

    @Test
    fun `the group shows only while the editor shows its text`(robot: FxRobot) {
        robot.onFx {
            val editor = Editor()
            val group = toolbar(editor).group

            assertTrue(group.isVisible)
            assertTrue(group.isManaged)
            editor.shown.value = false
            assertFalse(group.isVisible)
            assertFalse(group.isManaged)
            editor.shown.value = true
            assertTrue(group.isVisible)
        }
    }

    @Test
    fun `the Format dropdown has the groups with separators, the section submenu and the keys at the right edge`(
        robot: FxRobot,
    ) {
        robot.onFx {
            val toolbar = toolbar()
            val items = toolbar.formatButton.items

            assertEquals(
                listOf("Bold", "Italic", null, "Section", null, "List", null, "Image", "Table"),
                items.map { if (it is SeparatorMenuItem) null else it.text },
            )
            val boldItem = items[0] as CustomMenuItem
            assertEquals(bold.displayText, boldItem.keyText())
            assertEquals("", (items[1] as CustomMenuItem).keyText().orEmpty())
            assertTrue("format-key" in ((boldItem.content as HBox).children.last() as Label).styleClass)
            assertNull(boldItem.accelerator)
            boldItem.fire()
            (items[7] as CustomMenuItem).fire()
            assertEquals(listOf("b", "img"), ran)
            assertEquals(listOf<Node>(toolbar.formatButton, toolbar.formatButton), anchors)
        }
    }

    @Test
    fun `the section submenu and the section button list the entries and run them`(robot: FxRobot) {
        robot.onFx {
            val toolbar = toolbar()
            val submenu =
                toolbar.formatButton.items
                    .filterIsInstance<Menu>()
                    .single()
            val rows = submenu.items.filterIsInstance<CustomMenuItem>()
            assertEquals(listOf("Level 1", "Paragraph"), rows.map { it.text })
            assertEquals(altKey.displayText, rows[0].keyText())
            rows[1].fire()

            val section = toolbar.group.fullNodes[1].let { (it as HBox).children.single() as MenuButton }
            assertEquals("test-section", section.id)
            assertEquals("Section", section.accessibleText)
            assertEquals(listOf("Level 1", "Paragraph"), section.items.map { it.text })
            assertFalse(section.isFocusTraversable)
            section.items[0].fire()
            assertEquals(listOf("para", "level1"), ran)
        }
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

    /** Two rows of one menu, in the given order, laid out in scenes of their own. */
    private fun menuRows(shortFirst: Boolean): Pair<FormatRow, FormatRow> {
        val rows = mutableListOf<FormatRow>()
        val short = FormatRow(rows, Label("a"), Label(""))
        val long = FormatRow(rows, Label("a rather long label"), Label("Shortcut+Alt+X"))
        rows += if (shortFirst) listOf(short, long) else listOf(long, short)
        listOf(short, long).forEach {
            Scene(it)
            it.applyCss()
            it.requestLayout() // a region caches its preferred width until a layout request
        }
        return short to long
    }

    @Test
    fun `a Format row is as wide as the widest row of its menu, whichever comes first`(robot: FxRobot) {
        robot.onFx {
            val shortOwn = ownWidth("a", "")
            val longOwn = ownWidth("a rather long label", "Shortcut+Alt+X")
            assertTrue(longOwn > shortOwn, "the rows differ")

            listOf(true, false).forEach { shortFirst ->
                val (short, long) = menuRows(shortFirst)
                assertEquals(longOwn, short.prefWidth(-1.0), 0.01, "short row, short first: $shortFirst")
                assertEquals(longOwn, long.prefWidth(-1.0), 0.01, "long row, short first: $shortFirst")
            }
        }
    }

    @Test
    fun `the rows of the Format dropdown share one width, wider than the narrowest row's own`(robot: FxRobot) {
        robot.onFx {
            val rows =
                toolbar()
                    .formatButton.items
                    .filterIsInstance<CustomMenuItem>()
                    .map { it.content }
                    .filterIsInstance<FormatRow>()
            rows.forEach {
                Scene(it)
                it.applyCss()
                it.requestLayout()
            }

            val widths = rows.map { it.prefWidth(-1.0) }.toSet()
            assertEquals(1, widths.size, "one width for all rows: $widths")
            assertTrue(widths.single() > ownWidth("Italic", ""))
        }
    }

    @Test
    fun `the key of a Format row sits at the right edge`(robot: FxRobot) {
        robot.onFx {
            val rows =
                toolbar()
                    .formatButton.items
                    .filterIsInstance<CustomMenuItem>()
                    .map {
                        it.content
                    }.filterIsInstance<FormatRow>()

            assertTrue(rows.isNotEmpty())
            assertTrue(rows.all { HBox.getHgrow(it.children[1]) == Priority.ALWAYS })
        }
    }
}
