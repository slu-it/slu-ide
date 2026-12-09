package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.compactNodes
import dev.sluide.editors.core.fullNodes
import dev.sluide.editors.core.press
import dev.sluide.editors.markdown.markdownEditingParts
import dev.sluide.editors.markdown.markdownViewWith
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.CustomMenuItem
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.TextField
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.KeyCode
import javafx.scene.input.PickResult
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The Markdown editing helpers on a real Markdown view ([MarkdownEditingExtension], ADR 0206): one wiring test per
 * connection from the toolbar, the menu, the keys and the paste handler to the actions (their cases are
 * `MarkdownActionsTest`'s). Needs a display: buttons, menus, key routing and the focus exist only in a scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownEditingUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private var clipboard: String? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 400.0)
        stage.show()
    }

    private class Shown(
        val view: PreviewFileView,
        val editor: ExtensibleCodeEditor,
        val area: CodeArea,
        val handle: AutoCloseable?,
    )

    /** A Markdown view of [markdown] in [name], extended by the editing extension with [parts]. */
    private fun show(
        robot: FxRobot,
        markdown: String,
        parts: MarkdownEditingParts = MarkdownEditingParts(),
        name: String = "README.md",
        windows: Boolean = false,
        systemClipboard: Boolean = false,
    ): Shown {
        val file = dir.resolve(name).apply { writeText(markdown) }
        var handle: AutoCloseable? = null
        val extension =
            if (systemClipboard) {
                MarkdownEditingExtension(
                    parts,
                    windows,
                )
            } else {
                MarkdownEditingExtension(parts, windows) {
                    clipboard
                }
            }
        val extensions =
            CodeEditorExtensions().apply {
                add {
                    handle = extension.extend(it)
                    handle
                }
            }
        val opened = markdownViewWith(robot, file, extensions) { container.children.setAll(it) }
        return Shown(opened.view, opened.editor, opened.area, handle)
    }

    private fun FxRobot.select(
        shown: Shown,
        start: Int,
        end: Int = start,
    ) = interact {
        shown.area.requestFocus()
        shown.area.selectRange(start, end)
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun FxRobot.button(id: String): Button = lookup("#$id").queryAs(Button::class.java)

    private fun FxRobot.requestMenu(shown: Shown): ContextMenu {
        interact {
            val screen = shown.area.localToScreen(5.0, 5.0)
            Event.fireEvent(
                shown.area,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    5.0,
                    5.0,
                    screen.x,
                    screen.y,
                    false,
                    PickResult(shown.area, 5.0, 5.0),
                ),
            )
        }
        return checkNotNull(shown.area.contextMenu)
    }

    @Test
    fun `the Bold button wraps the selection and takes no focus`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)

        robot.interact { robot.button("markdown-bold").fire() }

        assertEquals("a **word** b", shown.area.text)
        assertEquals("word", shown.area.selectedText)
        assertFalse(robot.button("markdown-bold").isFocusTraversable)
        assertTrue(fx { shown.editor.dirty.value })
    }

    @Test
    fun `tooltips name the keys`(robot: FxRobot) {
        show(robot, "x")

        assertEquals("Bold (${MarkdownKeys.BOLD.displayText})", robot.button("markdown-bold").tooltip.text)
        assertEquals("Link (${MarkdownKeys.LINK.displayText})", robot.button("markdown-link").tooltip.text)
        val heading =
            robot
                .lookup("#markdown-heading")
                .queryAs(MenuButton::class.java)
                .tooltip.text
        assertEquals("Heading (${MarkdownKeys.heading(1).displayText}…6, 0)", heading)
        assertEquals("Italic (${MarkdownKeys.ITALIC.displayText})", robot.button("markdown-italic").tooltip.text)
        assertEquals(
            "Strikethrough (${MarkdownKeys.STRIKETHROUGH.displayText})",
            robot.button("markdown-strikethrough").tooltip.text,
        )
        assertEquals("Inline Code (${MarkdownKeys.CODE.displayText})", robot.button("markdown-code").tooltip.text)
        assertEquals("Bullet List", robot.button("markdown-bullets").tooltip.text)
    }

    @Test
    fun `on Windows the tooltips of the unbound keys name none`(robot: FxRobot) {
        show(robot, "x", windows = true)

        assertEquals("Link", robot.button("markdown-link").tooltip.text)
        assertEquals(
            "Heading",
            robot
                .lookup("#markdown-heading")
                .queryAs(MenuButton::class.java)
                .tooltip.text,
        )
        assertEquals("Bold (${MarkdownKeys.BOLD.displayText})", robot.button("markdown-bold").tooltip.text)
    }

    @Test
    fun `a Heading menu item sets the level of the caret's line`(robot: FxRobot) {
        val shown = show(robot, "one\ntwo")
        robot.select(shown, 5)
        val menu = robot.lookup("#markdown-heading").queryAs(MenuButton::class.java)

        assertEquals(
            listOf("Heading 1", "Heading 2", "Heading 3", "Heading 4", "Heading 5", "Heading 6", "Paragraph"),
            menu.items.map { it.text },
        )
        robot.interact { menu.items.single { it.text == "Heading 2" }.fire() }

        assertEquals("one\n## two", shown.area.text)
    }

    @Test
    fun `the Format submenu of the context menu applies an action`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)

        val menu = robot.requestMenu(shown)
        val format = menu.items.filterIsInstance<Menu>().single { it.text == "Format" }
        robot.interact { format.items.single { it.text == "Bold" }.fire() }

        assertEquals("a **word** b", shown.area.text)
        robot.interact { menu.hide() }
    }

    @Test
    fun `the key Shortcut+B wraps the selection`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)

        robot.press(shown.area, KeyCode.B, shortcut = true)

        assertEquals("a **word** b", shown.area.text)
    }

    @Test
    fun `Enter continues a list item`(robot: FxRobot) {
        val shown = show(robot, "- a")
        robot.select(shown, 3)

        robot.press(shown.area, KeyCode.ENTER)

        assertEquals("- a\n- ", shown.area.text)
    }

    @Test
    fun `Tab indents a list item below the one above`(robot: FxRobot) {
        val shown = show(robot, "- a\n- b")
        robot.select(shown, 7)

        robot.press(shown.area, KeyCode.TAB)

        assertEquals("- a\n  - b", shown.area.text)
    }

    @Test
    fun `the toolbar group shows in Source and Split mode and hides in Preview mode`(robot: FxRobot) {
        val shown = show(robot, "x")
        val group = robot.lookup(".markdown-edit-group").queryAs(ToolbarGroup::class.java)
        assertTrue(group.isVisible && group.isManaged, "Split")

        robot.interact { shown.view.mode.value = PreviewMode.PREVIEW }
        assertFalse(group.isVisible || group.isManaged, "Preview")

        robot.interact { shown.view.mode.value = PreviewMode.SOURCE }
        assertTrue(group.isVisible && group.isManaged, "Source")

        robot.interact { shown.view.mode.value = PreviewMode.SPLIT }
        assertTrue(group.isVisible && group.isManaged, "Split again")
    }

    @Test
    fun `Enter outside a list is left to the editor`(robot: FxRobot) {
        val shown = show(robot, "text")
        robot.select(shown, 4)

        robot.press(shown.area, KeyCode.ENTER)

        assertEquals("text\n", shown.area.text)
    }

    @Test
    fun `the Image and Table buttons show only while their hooks are set`(robot: FxRobot) {
        val none = show(robot, "x")
        // Hidden, but a click that still arrives must not call a hook that is not there.
        robot.interact {
            robot.button("markdown-image").fire()
            robot.button("markdown-table").fire()
        }
        assertFalse(robot.button("markdown-image").isVisible || robot.button("markdown-image").isManaged)
        assertFalse(robot.button("markdown-table").isVisible || robot.button("markdown-table").isManaged)
        assertNull(
            robot
                .requestMenu(none)
                .items
                .filterIsInstance<Menu>()
                .find { it.text == "Insert" },
        )

        var imageFor: ExtensibleCodeEditor? = null
        var anchor: Node? = null
        val set =
            show(
                robot,
                "x",
                MarkdownEditingParts(
                    insertImage = { imageFor = it },
                    insertTable = { _, node -> anchor = node },
                ),
            )
        val image = robot.button("markdown-image")
        val table = robot.button("markdown-table")
        assertTrue(image.isVisible && image.isManaged && table.isVisible && table.isManaged)
        robot.interact {
            image.fire()
            table.fire()
        }
        assertSame(set.editor, imageFor)
        assertSame(table, anchor)
        val insert =
            robot
                .requestMenu(set)
                .items
                .filterIsInstance<Menu>()
                .single { it.text == "Insert" }
        assertEquals(listOf("Image…", "Table…"), insert.items.map { it.text })
    }

    @Test
    fun `buttons, menu and keys are off while the editor is locked`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)
        val heading = robot.lookup("#markdown-heading").queryAs(MenuButton::class.java)
        assertFalse(heading.isDisabled || robot.button("markdown-bold").isDisabled, "enabled before")
        val lock = fx { shown.editor.lock() }

        assertTrue(robot.button("markdown-bold").isDisabled)
        assertTrue(robot.lookup("#markdown-heading").queryAs(MenuButton::class.java).isDisabled)
        robot.press(shown.area, KeyCode.B, shortcut = true)
        assertEquals("a word b", shown.area.text)
        val menu = robot.requestMenu(shown)
        val format = menu.items.filterIsInstance<Menu>().single { it.text.startsWith("Format") }
        assertEquals("Format (not editable)", format.text)
        assertTrue(format.isDisable)
        robot.interact { menu.hide() }

        robot.interact { lock.close() }
        assertFalse(robot.button("markdown-bold").isDisabled)
        assertFalse(heading.isDisabled)
        robot.press(shown.area, KeyCode.B, shortcut = true)
        assertEquals("a **word** b", shown.area.text)
    }

    @Test
    fun `Shortcut+V pastes a URL over a selection as a link`(robot: FxRobot) {
        val shown = show(robot, "see docs here")
        clipboard = "https://example.org/x"
        robot.select(shown, 4, 8)

        robot.press(shown.area, KeyCode.V, shortcut = true)

        assertEquals("see [docs](https://example.org/x) here", shown.area.text)
    }

    @Test
    fun `closing the handle removes the toolbar, the keys and the menu`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)
        assertNotNull(robot.lookup("#markdown-bold").tryQuery<Node>().orElse(null))

        robot.interact { shown.handle?.close() }

        assertNull(robot.lookup("#markdown-bold").tryQuery<Node>().orElse(null))
        robot.press(shown.area, KeyCode.B, shortcut = true)
        assertEquals("a word b", shown.area.text)
        clipboard = "https://example.org"
        robot.press(shown.area, KeyCode.V, shortcut = true)
        assertFalse(shown.area.text.contains("]("), "the paste handler is gone: ${shown.area.text}")
        val menu = robot.requestMenu(shown)
        assertTrue(menu.items.filterIsInstance<Menu>().none { it.text.startsWith("Format") })
        robot.interact { menu.hide() }
    }

    @Test
    fun `each toolbar button applies its action`(robot: FxRobot) {
        val shown = show(robot, "w")
        listOf(
            "markdown-bold" to "**w**",
            "markdown-italic" to "*w*",
            "markdown-strikethrough" to "~~w~~",
            "markdown-code" to "`w`",
            "markdown-bullets" to "- w",
            "markdown-numbers" to "1. w",
            "markdown-tasks" to "- [ ] w",
            "markdown-quote" to "> w",
            "markdown-link" to "[w]()",
        ).forEach { (id, expected) ->
            robot.interact {
                shown.area.replaceText("w")
                shown.area.selectAll()
                robot.button(id).fire()
            }
            assertEquals(expected, shown.area.text, id)
        }
    }

    @Test
    fun `the toolbar buttons take the shared toolbar look`(robot: FxRobot) {
        show(robot, "x")
        WaitForAsyncUtils.waitForFxEvents()

        // The toolbar's padding (2 10) rather than the theme's button padding, and its 24 px height.
        assertEquals(10.0, robot.button("markdown-bold").padding.left)
        assertEquals(24.0, robot.button("markdown-bold").height)
        val heading = robot.lookup("#markdown-heading").queryAs(MenuButton::class.java)
        assertEquals(10.0, heading.padding.left)
        assertFalse(heading.isFocusTraversable)
        assertEquals("Heading", heading.accessibleText)
    }

    private fun FxRobot.format(): MenuButton = lookup("#markdown-format").queryAs(MenuButton::class.java)

    /** The menu's items by text, a separator as "-", a submenu with its items in brackets. */
    private fun outline(items: List<MenuItem>): List<String> =
        items.map {
            when (it) {
                is SeparatorMenuItem -> "-"
                is Menu -> "${it.text}[${outline(it.items).joinToString()}]"
                else -> it.text
            }
        }

    private fun allItems(items: List<MenuItem>): List<MenuItem> =
        items.flatMap { if (it is Menu) allItems(it.items) else listOf(it) }

    @Test
    fun `the compact form is a Format dropdown with the sections of the toolbar`(robot: FxRobot) {
        show(robot, "x", MarkdownEditingParts(insertImage = {}, insertTable = { _, _ -> }))
        val group = robot.lookup(".markdown-edit-group").queryAs(ToolbarGroup::class.java)

        assertEquals(listOf(robot.format()), group.compactNodes)
        assertEquals("Format", robot.format().text)
        assertFalse(robot.format().isFocusTraversable)
        assertEquals(
            listOf(
                "Bold",
                "Italic",
                "Strikethrough",
                "Inline Code",
                "-",
                "Heading[Heading 1, Heading 2, Heading 3, Heading 4, Heading 5, Heading 6, Paragraph]",
                "-",
                "Bullet List",
                "Numbered List",
                "Task List",
                "Quote",
                "-",
                "Link",
                "Image",
                "Table",
            ),
            outline(robot.format().items),
        )
    }

    @Test
    fun `each Format item does what the button of the same name does`(robot: FxRobot) {
        val shown = show(robot, "w")
        val group = robot.lookup(".markdown-edit-group").queryAs(ToolbarGroup::class.java)
        val buttons =
            group.fullNodes
                .flatMap { (it as HBox).children }
                .filterIsInstance<Button>()
                .filter { it.isManaged }
        assertEquals(9, buttons.size)

        fun textAfter(fire: () -> Unit): String {
            robot.interact {
                shown.area.replaceText("w")
                shown.area.selectAll()
                fire()
            }
            return shown.area.text
        }
        buttons.forEach { button ->
            val item = allItems(robot.format().items).single { it.text == button.accessibleText }
            val byButton = textAfter { button.fire() }
            assertNotEquals("w", byButton, "the button ${button.accessibleText} does something")
            assertEquals(byButton, textAfter { item.fire() }, button.accessibleText)
        }
    }

    @Test
    fun `the Format menu's heading items set the level of a heading line or make it a paragraph`(robot: FxRobot) {
        val shown = show(robot, "## w")
        listOf("Heading 3" to "### w", "Heading 1" to "# w", "Paragraph" to "w").forEach { (label, expected) ->
            robot.interact {
                shown.area.replaceText("## w")
                shown.area.selectAll()
                allItems(robot.format().items).single { it.text == label }.fire()
            }
            assertEquals(expected, shown.area.text, label)
        }
    }

    @Test
    fun `the Format menu is disabled while the editor is locked`(robot: FxRobot) {
        val shown = show(robot, "x")
        assertFalse(robot.format().isDisabled, "enabled before")

        val lock = fx { shown.editor.lock() }
        assertTrue(robot.format().isDisabled)

        robot.interact { lock.close() }
        assertFalse(robot.format().isDisabled)
    }

    @Test
    fun `the Image and Table items of the Format menu follow the hooks and the Table popup anchors to the menu`(
        robot: FxRobot,
    ) {
        show(robot, "x")
        val hidden = robot.format().items.filter { it.text == "Image" || it.text == "Table" }
        assertEquals(2, hidden.size)
        assertTrue(hidden.none { it.isVisible }, "no hooks, no items")

        var imageFor: ExtensibleCodeEditor? = null
        var anchor: Node? = null
        val set =
            show(
                robot,
                "x",
                MarkdownEditingParts(insertImage = { imageFor = it }, insertTable = { _, node -> anchor = node }),
            )
        val items = robot.format().items.filter { it.text == "Image" || it.text == "Table" }
        assertTrue(items.all { it.isVisible })
        robot.interact { items.forEach { it.fire() } }

        assertSame(set.editor, imageFor)
        assertSame(robot.format(), anchor)
    }

    /** The key text a Format item shows at its right edge, null when it shows none. */
    private fun keyShown(item: MenuItem): String? =
        ((item as? CustomMenuItem)?.content as? HBox)
            ?.children
            ?.filterIsInstance<Label>()
            ?.singleOrNull { "format-key" in it.styleClass }
            ?.text

    @Test
    fun `Format items show their keys, and on Windows none of the unbound ones`(robot: FxRobot) {
        show(robot, "x")
        val items = allItems(robot.format().items)
        assertEquals(MarkdownKeys.BOLD.displayText, keyShown(items.single { it.text == "Bold" }))
        assertEquals(MarkdownKeys.LINK.displayText, keyShown(items.single { it.text == "Link" }))
        assertEquals(MarkdownKeys.heading(2).displayText, keyShown(items.single { it.text == "Heading 2" }))
        assertNull(keyShown(items.single { it.text == "Quote" }))

        show(robot, "x", windows = true)
        val onWindows = allItems(robot.format().items)
        assertEquals(MarkdownKeys.BOLD.displayText, keyShown(onWindows.single { it.text == "Bold" }))
        assertNull(keyShown(onWindows.single { it.text == "Link" }))
    }

    private fun rowOf(
        robot: FxRobot,
        label: String,
    ): HBox = (allItems(robot.format().items).single { it.text == label } as CustomMenuItem).content as HBox

    @Test
    fun `the rows of the open Format menu span it, keys at the right edge, and a click at a row's right end applies it`(
        robot: FxRobot,
    ) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)
        robot.interact { robot.format().show() }

        val bold = rowOf(robot, "Bold")
        val strike = rowOf(robot, "Strikethrough")

        fun keyEnd(row: HBox) = row.children.last().let { it.localToScreen(it.boundsInLocal).maxX }
        assertEquals(keyEnd(strike), keyEnd(bold), 0.5, "the keys end at the same x")
        assertEquals(strike.width, bold.width, 0.5, "the rows are equally wide")
        listOf(bold, strike).flatMap { it.children.filterIsInstance<Label>() }.forEach {
            assertTrue(it.width >= it.prefWidth(-1.0) - 0.5, "'${it.text}' is not cut short")
        }

        // The x is the long row's right end, the y the short one's middle.
        val x = strike.localToScreen(strike.boundsInLocal).maxX - 4
        val boldBounds = bold.localToScreen(bold.boundsInLocal)
        val y = (boldBounds.minY + boldBounds.maxY) / 2
        robot.clickOn(Point2D(x, y)) // which node a real pointer hits is the point

        assertEquals("a **word** b", shown.area.text)
        assertFalse(robot.format().isShowing, "the menu hides")
    }

    @Test
    fun `a Format item sets no scene accelerator, so Shortcut+B fires once in the text and not outside it`(
        robot: FxRobot,
    ) {
        val shown = show(robot, "a word b")
        val outside = TextField()
        robot.interact { container.children += outside }
        robot.select(shown, 2, 6)

        assertTrue(allItems(robot.format().items).all { it.accelerator == null })
        robot.press(shown.area, KeyCode.B, shortcut = true)
        assertEquals("a **word** b", shown.area.text, "once: twice would take the stars off again")

        robot.interact { outside.requestFocus() }
        robot.press(outside, KeyCode.B, shortcut = true)
        assertEquals("a **word** b", shown.area.text, "a key outside the text is not the editor's")
    }

    @Test
    fun `Link takes the URL on the system clipboard, and none when it holds no text`(robot: FxRobot) {
        val shown = show(robot, "see w", systemClipboard = true)

        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("https://example.org/x") })
        }
        robot.select(shown, 4, 5)
        robot.interact { robot.button("markdown-link").fire() }
        assertEquals("see [w](https://example.org/x)", shown.area.text)

        robot.interact {
            Clipboard.getSystemClipboard().clear()
            shown.area.replaceText("see w")
        }
        robot.select(shown, 4, 5)
        robot.interact { robot.button("markdown-link").fire() }
        assertEquals("see [w]()", shown.area.text)
    }

    @Test
    fun `Shortcut+V without a selection pastes the clipboard's text as the editor does`(robot: FxRobot) {
        val shown = show(robot, "ab")
        clipboard = "https://example.org"
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("X") })
        }
        robot.select(shown, 1)

        robot.press(shown.area, KeyCode.V, shortcut = true)

        assertEquals("aXb", shown.area.text)
    }

    @Test
    fun `the menu's Paste stays disabled without text on the clipboard`(robot: FxRobot) {
        val shown = show(robot, "ab")
        robot.interact { Clipboard.getSystemClipboard().clear() }

        val menu = robot.requestMenu(shown)

        assertTrue(menu.items.single { it.text == "Paste" }.isDisable)
        robot.interact { menu.hide() }
    }

    @Test
    fun `Tab in a table moves to the next cell and aligns the table, Shift+Tab goes back`(robot: FxRobot) {
        val shown = show(robot, "| a | b |\n|-|-|\n| 1 | 2 |", markdownEditingParts())
        robot.select(shown, 3)

        robot.press(shown.area, KeyCode.TAB)

        assertEquals("| a   | b   |\n| --- | --- |\n| 1   | 2   |", fx { shown.area.text })
        assertEquals("b", fx { shown.area.selectedText })
        robot.press(shown.area, KeyCode.TAB, shift = true)
        assertEquals("a", fx { shown.area.selectedText })
        robot.interact { shown.area.undo() }
        assertEquals(
            "| a | b |\n|-|-|\n| 1 | 2 |",
            fx { shown.area.text },
            "the move and the alignment are one undo step",
        )
    }

    @Test
    fun `Enter in a table adds a row below`(robot: FxRobot) {
        val shown = show(robot, "| a | b |\n|-|-|\n| 1 | 2 |", markdownEditingParts())
        robot.select(shown, 18)

        robot.press(shown.area, KeyCode.ENTER)

        assertEquals("| a   | b   |\n| --- | --- |\n| 1   | 2   |\n|     |     |", fx { shown.area.text })
        assertEquals(44, fx { shown.area.caretPosition }, "in the new row's first cell")
    }

    @Test
    fun `the Table submenu shows in a table and applies its actions`(robot: FxRobot) {
        val shown = show(robot, "| a | b |\n|-|-|\n| 1 | 2 |\n\ntext", markdownEditingParts())
        robot.select(shown, 0)

        val menu = robot.requestMenu(shown)
        val table = menu.items.filterIsInstance<Menu>().single { it.text == "Table" }
        robot.interact { table.items.single { it.text == "Insert Column Right" }.fire() }

        assertEquals("| a   |     | b   |\n| --- | --- | --- |\n| 1   |     | 2   |\n\ntext", fx { shown.area.text })
        robot.interact { menu.hide() }
    }

    @Test
    fun `the Table button opens the Insert Table popup, whose Enter inserts a Markdown table`(robot: FxRobot) {
        val shown = show(robot, "text", markdownEditingParts())
        robot.select(shown, 4)

        robot.interact { robot.button("markdown-table").fire() }

        val popup = fx { Window.getWindows().filterIsInstance<Popup>().singleOrNull { it.isShowing } }
        assertNotNull(popup?.scene?.lookup(".insert-table-grid"), "the popup shows its grid")
        robot.press(shown.area, KeyCode.ENTER)
        assertEquals(
            "text\n\n| Column 1 | Column 2 | Column 3 |\n| -------- | -------- | -------- |\n" +
                "|          |          |          |\n|          |          |          |",
            fx { shown.area.text },
        )
        assertEquals("Column 1", fx { shown.area.selectedText })
        assertTrue(fx { shown.editor.dirty.value }, "the user's edit")
    }

    @Test
    fun `a file that is not Markdown gets nothing`(robot: FxRobot) {
        val shown = show(robot, "a word b", name = "notes.txt")

        assertNull(shown.handle)
        assertNull(robot.lookup("#markdown-bold").tryQuery<Node>().orElse(null))
    }
}
