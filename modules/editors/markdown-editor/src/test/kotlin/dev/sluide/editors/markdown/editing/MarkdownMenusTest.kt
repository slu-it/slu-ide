package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.layout.Region
import javafx.util.Subscription
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** [MarkdownMenus] on an editor that only answers what the menus ask of it. */
internal class MarkdownMenusTest {
    private class FakeEditor(
        override val canApplyEdits: Boolean = true,
        override val popupOwner: Node? = null,
    ) : ExtensibleCodeEditor {
        override val file = SimpleObjectProperty(Path.of("/w/README.md"))
        override val lineCount: Int get() = 1

        override fun lineText(line: Int) = ""

        override val shownLines: IntRange get() = IntRange.EMPTY

        override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) {}

        override fun refreshGutter() {}
    }

    private val anchor = Region()

    private fun menus(
        marked: String,
        editor: ExtensibleCodeEditor = FakeEditor(),
        parts: MarkdownEditingParts = MarkdownEditingParts(),
        windows: Boolean = false,
    ): Pair<MarkdownMenus, FakeTarget> {
        val target = FakeTarget(marked)
        return MarkdownMenus(editor, MarkdownActions(target) { null }, parts, anchor, windows) to target
    }

    private fun MarkdownMenus.submenu(label: String) = items().filterIsInstance<Menu>().single { it.text == label }

    private fun Menu.item(label: String) = items.single { it.text == label }

    @ParameterizedTest
    @CsvSource(
        "Bold,**a**",
        "Italic,*a*",
        "Strikethrough,~~a~~",
        "Inline Code,`a`",
        "Link,[a]()",
        "Bullet List,- a",
        "Numbered List,1. a",
        "Task List,- [ ] a",
        "Toggle Task,- [ ] a",
        "Quote,> a",
    )
    fun `a Format item applies its action`(
        label: String,
        expected: String,
    ) {
        val (menus, target) = menus("⟨a⟩")
        menus.submenu("Format").item(label).fire()
        assertEquals(
            expected,
            target.result
                ?.replace("⟨", "")
                ?.replace("⟩", "")
                ?.replace("‸", ""),
        )
    }

    @Test
    fun `the Format items for code block and rule apply theirs`() {
        val (code, codeTarget) = menus("⟨a⟩")
        code.submenu("Format").item("Code Block").fire()
        assertEquals(
            "```\na\n```",
            codeTarget.result
                ?.replace("⟨", "")
                ?.replace("⟩", "")
                ?.replace("‸", ""),
        )
        val (rule, ruleTarget) = menus("x\n‸")
        rule.submenu("Format").item("Horizontal Rule").fire()
        assertTrue(ruleTarget.result.orEmpty().contains("---"))
    }

    @Test
    fun `the Heading submenu sets each level and Paragraph removes it`() {
        (1..6).forEach { level ->
            val (menus, target) = menus("‸h")
            (menus.submenu("Format").item("Heading") as Menu).item("Heading $level").fire()
            assertEquals("#".repeat(level) + " ‸h", target.result, "level $level")
        }
        val (menus, target) = menus("# ‸h")
        (menus.submenu("Format").item("Heading") as Menu).item("Paragraph").fire()
        assertEquals("‸h", target.result)
    }

    @Test
    fun `the items show their keys, except the Shortcut+Alt ones on Windows`() {
        val format = menus("‸").first.submenu("Format")
        assertEquals(MarkdownKeys.BOLD, format.item("Bold").accelerator)
        assertEquals(MarkdownKeys.ITALIC, format.item("Italic").accelerator)
        assertEquals(MarkdownKeys.STRIKETHROUGH, format.item("Strikethrough").accelerator)
        assertEquals(MarkdownKeys.CODE, format.item("Inline Code").accelerator)
        assertEquals(MarkdownKeys.TOGGLE_TASK, format.item("Toggle Task").accelerator)
        assertEquals(MarkdownKeys.LINK, format.item("Link").accelerator)
        assertEquals(MarkdownKeys.heading(2), (format.item("Heading") as Menu).item("Heading 2").accelerator)
        assertNull(format.item("Bullet List").accelerator)

        val onWindows = menus("‸", windows = true).first.submenu("Format")
        assertEquals(MarkdownKeys.BOLD, onWindows.item("Bold").accelerator)
        assertNull(onWindows.item("Link").accelerator)
        assertNull(onWindows.item("Toggle Task").accelerator)
        assertNull((onWindows.item("Heading") as Menu).item("Heading 2").accelerator)
    }

    @Test
    fun `a locked or read-only editor gets disabled submenus that say so`() {
        val parts = MarkdownEditingParts(insertImage = {})
        val (menus, _) = menus("‸", FakeEditor(canApplyEdits = false), parts)
        val labels = menus.items().map { it.text to it.isDisable }
        assertEquals(listOf("Format (not editable)" to true, "Insert (not editable)" to true), labels)
    }

    @Test
    fun `Insert shows only while a hook or an item of a later part gives entries`() {
        assertEquals(listOf("Format"), menus("‸").first.items().map { it.text })

        val withImage = menus("‸", parts = MarkdownEditingParts(insertImage = {})).first
        assertEquals(listOf("Image…"), withImage.submenu("Insert").items.map { it.text })

        val extra = MarkdownEditingParts(insertItems = { listOf(MenuItem("Paste Image…")) })
        assertEquals(
            listOf("Paste Image…"),
            menus("‸", parts = extra)
                .first
                .submenu("Insert")
                .items
                .map { it.text },
        )
    }

    @Test
    fun `Image and Table call their hooks, the table with the editor's text area or else the button`() {
        val images = mutableListOf<ExtensibleCodeEditor>()
        val anchors = mutableListOf<Node>()
        val parts = MarkdownEditingParts(insertImage = { images += it }, insertTable = { _, node -> anchors += node })

        val editor = FakeEditor()
        val plain = menus("‸", editor, parts).first.submenu("Insert")
        plain.item("Image…").fire()
        plain.item("Table…").fire()
        assertSame(editor, images.single())
        assertSame(anchor, anchors.single())

        val area = Region()
        val inArea = menus("‸", FakeEditor(popupOwner = area), parts).first.submenu("Insert")
        inArea.item("Table…").fire()
        assertSame(area, anchors.last())
    }
}
