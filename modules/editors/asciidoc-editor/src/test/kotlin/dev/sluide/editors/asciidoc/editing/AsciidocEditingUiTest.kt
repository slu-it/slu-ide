package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.compactNodes
import dev.sluide.editors.core.fullNodes
import dev.sluide.editors.core.press
import dev.sluide.editors.markupediting.RecordingEditor
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.CustomMenuItem
import javafx.scene.control.Menu
import javafx.scene.control.MenuButton
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.KeyCode
import javafx.scene.input.PickResult
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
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
 * The AsciiDoc editing helpers on a real code view ([AsciidocEditingExtension], ADR 0212): one wiring test per
 * connection from the toolbar, the Format dropdown, the keys, the context menu and the paste handler to the actions
 * (their cases are `AsciidocActionsTest`'s). Needs a display: buttons, menus, key routing and focus exist only in a
 * scene; the "Source Block…" language question is a fake, because a real dialog blocks the FX thread.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocEditingUiTest {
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
        val view: FileView,
        val editor: ExtensibleCodeEditor,
        val area: CodeArea,
        val handle: AutoCloseable?,
    )

    /** A code view of [name] holding [text], extended by the editing extension with [parts]. */
    private fun show(
        robot: FxRobot,
        text: String,
        name: String = "guide.adoc",
        parts: AsciidocEditingParts = AsciidocEditingParts(),
        language: String? = "kotlin",
        systemClipboard: Boolean = false,
    ): Shown {
        val file = dir.resolve(name).apply { writeText(text) }
        var handle: AutoCloseable? = null
        var editor: ExtensibleCodeEditor? = null
        val extension =
            if (systemClipboard) {
                AsciidocEditingExtension(parts, windows = false, askLanguage = { language })
            } else {
                AsciidocEditingExtension(parts, windows = false, { clipboard }) { language }
            }
        val extensions =
            CodeEditorExtensions().apply {
                add {
                    handle = extension.extend(it)
                    editor = it
                    handle
                }
            }
        val view = fx<FileView> { KotlinSampleViewer().open(file) }
        robot.interact {
            container.children.setAll(view.node)
            view.host = host(extensions)
        }
        WaitForAsyncUtils.waitForFxEvents()
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        return Shown(view, checkNotNull(editor), area, handle)
    }

    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun FxRobot.select(
        shown: Shown,
        start: Int,
        end: Int = start,
    ) = interact {
        shown.area.requestFocus()
        shown.area.selectRange(start, end)
    }

    private fun FxRobot.button(id: String): Button =
        assertNotNull(lookup("#$id").queryAllAs(Button::class.java).firstOrNull(), "button $id")

    private fun FxRobot.group(): ToolbarGroup =
        assertNotNull(lookup(".asciidoc-edit-group").queryAllAs(ToolbarGroup::class.java).firstOrNull(), "group")

    private fun FxRobot.format(): MenuButton =
        assertNotNull(lookup("#asciidoc-format").queryAllAs(MenuButton::class.java).firstOrNull(), "format")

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
    fun `the Bold button marks the selection and takes no focus`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)

        robot.interact { robot.button("asciidoc-bold").fire() }

        assertEquals("a *word* b", shown.area.text)
        assertEquals("word", shown.area.selectedText)
        assertFalse(robot.button("asciidoc-bold").isFocusTraversable)
    }

    @Test
    fun `a Section menu item sets the level of the caret's line`(robot: FxRobot) {
        val shown = show(robot, "one\ntwo")
        robot.select(shown, 5)
        val menu =
            assertNotNull(
                robot.lookup("#asciidoc-section").queryAllAs(MenuButton::class.java).firstOrNull(),
                "section menu",
            )

        assertEquals(
            listOf(
                "Document Title",
                "Section Level 1",
                "Section Level 2",
                "Section Level 3",
                "Section Level 4",
                "Section Level 5",
                "Paragraph",
            ),
            menu.items.map { it.text },
        )
        robot.interact { menu.items.single { it.text == "Section Level 2" }.fire() }

        assertEquals("one\n=== two", shown.area.text)
    }

    @Test
    fun `the compact form is a Format dropdown whose items do what the buttons do`(robot: FxRobot) {
        val shown = show(robot, "w")
        val group = robot.group()
        assertEquals(listOf(robot.format()), group.compactNodes)
        assertEquals("Format", robot.format().text)
        val buttons =
            group.fullNodes
                .flatMap { (it as HBox).children }
                .filterIsInstance<Button>()
                .filter { it.isManaged }
        assertEquals(9, buttons.size, "Image and Table stay hidden without their hooks")

        fun allItems(items: List<javafx.scene.control.MenuItem>): List<javafx.scene.control.MenuItem> =
            items.flatMap { if (it is Menu) allItems(it.items) else listOf(it) }

        fun textAfter(fire: () -> Unit): String {
            robot.interact {
                shown.area.replaceText("w")
                shown.area.selectAll()
                fire()
            }
            return shown.area.text
        }
        buttons.forEach { button ->
            val item = allItems(robot.format().items).single { it.text == button.accessibleText && it.isVisible }
            assertTrue(item is CustomMenuItem)
            val byButton = textAfter { button.fire() }
            assertNotEquals("w", byButton, "the button ${button.accessibleText} does something")
            assertEquals(byButton, textAfter { item.fire() }, button.accessibleText)
        }
    }

    @Test
    fun `the buttons show their keys in the tooltips and the Format dropdown shows the section keys`(robot: FxRobot) {
        show(robot, "w")

        assertEquals("Bold (${AsciidocKeys.BOLD.displayText})", robot.button("asciidoc-bold").tooltip.text)
        assertEquals("Italic (${AsciidocKeys.ITALIC.displayText})", robot.button("asciidoc-italic").tooltip.text)
        assertEquals(
            "Strikethrough (${AsciidocKeys.STRIKETHROUGH.displayText})",
            robot.button("asciidoc-strikethrough").tooltip.text,
        )
        assertEquals(
            "Monospace (${AsciidocKeys.MONOSPACE.displayText})",
            robot.button("asciidoc-monospace").tooltip.text,
        )
        assertEquals("Link (${AsciidocKeys.LINK.displayText})", robot.button("asciidoc-link").tooltip.text)
        assertEquals("Bullet List", robot.button("asciidoc-bullets").tooltip.text)
        val section = assertNotNull(robot.lookup("#asciidoc-section").queryAllAs(MenuButton::class.java).firstOrNull())
        val hint = AsciidocKeys.section(1).displayText.dropLast(1)
        assertEquals("Section ($hint" + "1…5, 0)", section.tooltip.text)
        val submenu =
            robot
                .format()
                .items
                .filterIsInstance<Menu>()
                .single { it.text == "Section" }
        val keys =
            submenu.items.filterIsInstance<CustomMenuItem>().associate { item ->
                item.text to ((item.content as HBox).children.last() as javafx.scene.control.Label).text
            }
        assertEquals(AsciidocKeys.section(3).displayText, keys["Section Level 3"])
        assertEquals(AsciidocKeys.section(0).displayText, keys["Paragraph"])
    }

    @Test
    fun `the Image and Table buttons show with their hooks and call them`(robot: FxRobot) {
        val images = mutableListOf<ExtensibleCodeEditor>()
        val tables = mutableListOf<Pair<ExtensibleCodeEditor, javafx.scene.Node>>()
        var tableEditor: ExtensibleCodeEditor? = null
        val shown =
            show(
                robot,
                "w",
                parts =
                    AsciidocEditingParts(
                        insertImage = { images += it },
                        insertTable = { editor, anchor ->
                            tableEditor = editor
                            tables += editor to anchor
                        },
                    ),
            )
        val image = robot.button("asciidoc-image")
        val table = robot.button("asciidoc-table")

        assertTrue(image.isVisible && image.isManaged)
        assertTrue(table.isVisible && table.isManaged)
        robot.interact {
            image.fire()
            table.fire()
        }

        assertEquals(1, images.size, "image hook calls")
        assertSame(shown.editor, images[0])
        assertEquals(1, tables.size, "table hook calls")
        assertSame(shown.editor, tableEditor)
        assertSame(table, tables[0].second)
    }

    @Test
    fun `the hidden Image and Table buttons do nothing when a click arrives without their hooks`(robot: FxRobot) {
        val shown = show(robot, "x")
        // Hidden, but a click that still arrives must not call a hook that is not there.
        robot.interact {
            robot.button("asciidoc-image").fire()
            robot.button("asciidoc-table").fire()
        }

        assertFalse(robot.button("asciidoc-image").isVisible || robot.button("asciidoc-image").isManaged)
        assertFalse(robot.button("asciidoc-table").isVisible || robot.button("asciidoc-table").isManaged)
        assertEquals("x", shown.area.text)
    }

    @Test
    fun `the paste wiring reads the real system clipboard by default`(robot: FxRobot) {
        val shown = show(robot, "see docs", systemClipboard = true)
        robot.select(shown, 4, 8)
        // The clipboard is shared state: set right before the key press.
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("https://example.org") })
        }

        robot.press(shown.area, KeyCode.V, shortcut = true)

        assertEquals("see https://example.org[docs]", shown.area.text)
    }

    @Test
    fun `the Document Title item of the Section menu makes the line the document title`(robot: FxRobot) {
        val shown = show(robot, "one")
        robot.select(shown, 1)
        val menu = assertNotNull(robot.lookup("#asciidoc-section").queryAllAs(MenuButton::class.java).firstOrNull())

        robot.interact { menu.items.first { it.text == "Document Title" }.fire() }

        assertEquals("= one", shown.area.text)
    }

    @Test
    fun `the keys Shortcut+B and Shortcut+Alt+2 reach their actions`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)

        robot.press(shown.area, KeyCode.B, shortcut = true)
        assertEquals("a *word* b", shown.area.text)

        robot.select(shown, 0)
        robot.press(shown.area, KeyCode.DIGIT2, shortcut = true, alt = true)
        assertEquals("=== a *word* b", shown.area.text)
    }

    @Test
    fun `Enter and Tab are left to the editor while no part has hooks`(robot: FxRobot) {
        val shown = show(robot, "text")
        robot.select(shown, 4)

        robot.press(shown.area, KeyCode.ENTER)

        assertEquals("text\n", shown.area.text)
    }

    @Test
    fun `the Format submenu of the context menu applies an action`(robot: FxRobot) {
        val shown = show(robot, "a word b")
        robot.select(shown, 2, 6)

        val menu = robot.requestMenu(shown)
        val format =
            assertNotNull(menu.items.filterIsInstance<Menu>().firstOrNull { it.text == "Format" }, "Format submenu")
        robot.interact { format.items.single { it.text == "Bold" }.fire() }

        assertEquals("a *word* b", shown.area.text)
        robot.interact { menu.hide() }
    }

    @Test
    fun `Source Block in the Insert menu inserts what the language question answers`(robot: FxRobot) {
        val shown = show(robot, "code", language = "kotlin")
        robot.select(shown, 0, 4)

        val menu = robot.requestMenu(shown)
        val insert =
            assertNotNull(menu.items.filterIsInstance<Menu>().firstOrNull { it.text == "Insert" }, "Insert submenu")
        robot.interact { insert.items.single { it.text == "Source Block…" }.fire() }

        assertEquals("[source,kotlin]\n----\ncode\n----", shown.area.text)
        robot.interact { menu.hide() }
    }

    @Test
    fun `a URL pasted over a selection becomes a link, and a paste without selection is the editor's`(robot: FxRobot) {
        val shown = show(robot, "see docs")
        clipboard = "https://example.org"
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("https://example.org") })
        }
        robot.select(shown, 4, 8)

        robot.press(shown.area, KeyCode.V, shortcut = true)

        assertEquals("see https://example.org[docs]", shown.area.text)

        robot.interact { shown.area.replaceText("ab") }
        robot.select(shown, 1)
        robot.press(shown.area, KeyCode.V, shortcut = true)
        assertEquals("ahttps://example.orgb", shown.area.text)
    }

    @Test
    fun `a file that is no AsciiDoc gets no group and no menu`(robot: FxRobot) {
        val shown = show(robot, "x", name = "notes.md")

        assertNull(shown.handle)
        assertTrue(robot.lookup(".asciidoc-edit-group").queryAll<javafx.scene.Node>().isEmpty())
        val menu = robot.requestMenu(shown)
        assertTrue(menu.items.none { it.text == "Format" })
        robot.interact { menu.hide() }
    }

    @Test
    fun `closing the extension's handle removes the group and the menus`(robot: FxRobot) {
        val shown = show(robot, "x")
        assertNotNull(robot.group())

        robot.interact { shown.handle?.close() }

        assertTrue(robot.lookup(".asciidoc-edit-group").queryAll<javafx.scene.Node>().isEmpty())
        robot.select(shown, 0, 1)
        robot.press(shown.area, KeyCode.B, shortcut = true)
        assertEquals("x", shown.area.text, "the key is unbound")
        clipboard = "https://example.org"
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("https://example.org") })
        }
        robot.press(shown.area, KeyCode.V, shortcut = true)
        assertEquals("https://example.org", shown.area.text, "the paste handler is removed")
        val menu = robot.requestMenu(shown)
        assertTrue(menu.items.none { it.text == "Format" })
        robot.interact { menu.hide() }
    }

    @Test
    fun `the extension binds the keys of the platform, the Shortcut+Alt ones not on Windows`() {
        val off = RecordingEditor(Path.of("/w/guide.adoc"))
        AsciidocEditingExtension(windows = false, clipboardText = { null }).extend(off)
        assertEquals(12, off.keys.size)
        assertTrue(off.keys.none { it.item.second }, "no key is added first: popups' keys come before")

        val on = RecordingEditor(Path.of("/w/guide.asciidoc"))
        AsciidocEditingExtension(windows = true, clipboardText = { null }).extend(on)
        assertEquals(
            listOf(
                AsciidocKeys.BOLD,
                AsciidocKeys.ITALIC,
                AsciidocKeys.STRIKETHROUGH,
                AsciidocKeys.MONOSPACE,
            ),
            on.keys.map {
                it.item.first
            },
        )
    }

    @Test
    fun `the extension adds one toolbar group of the editing rank and does not attach to confidential content`() {
        val editor = RecordingEditor(Path.of("/w/GUIDE.ADOC"))
        val extension = AsciidocEditingExtension(clipboardText = { null })
        assertNotNull(extension.extend(editor))
        assertEquals(1, editor.toolbars.size, "toolbar additions")
        assertEquals(1, editor.toolbars[0].item.size, "toolbar groups")
        val group = editor.toolbars[0].item[0] as ToolbarGroup
        assertEquals(ToolbarGroup.Rank.EDITING, group.compactRank)
        assertEquals(1, editor.pastes.size)
        assertFalse(extension.attachesToConfidential)
    }
}
