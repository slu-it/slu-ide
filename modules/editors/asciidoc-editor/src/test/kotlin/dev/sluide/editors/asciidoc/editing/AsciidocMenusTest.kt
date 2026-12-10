package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.FakeTarget
import dev.sluide.editors.markupediting.RecordingEditor
import javafx.scene.Node
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.layout.Region
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** [AsciidocMenus] on a [RecordingEditor], which records what the menus ask of it. */
internal class AsciidocMenusTest {
    private val anchor = Region()

    private fun menus(
        marked: String,
        editor: ExtensibleCodeEditor = RecordingEditor(),
        parts: AsciidocEditingParts = AsciidocEditingParts(),
        windows: Boolean = false,
        language: String? = null,
    ): Pair<AsciidocMenus, FakeTarget> {
        val target = FakeTarget(marked)
        return AsciidocMenus(editor, AsciidocActions(target, parts, { null }, { language }), parts, anchor, windows) to
            target
    }

    private fun AsciidocMenus.submenu(label: String) = items().filterIsInstance<Menu>().single { it.text == label }

    private fun Menu.item(label: String) = items.single { it.text == label }

    private fun FakeTarget.plain() = result?.filter { it !in "⟨⟩‸" }

    @Test
    fun `the Format submenu has the marks, the section submenu, the lists, quote, link, code block and rule`() {
        val format = menus("‸").first.submenu("Format")
        assertEquals(
            listOf(
                "Bold",
                "Italic",
                "Strikethrough",
                "Monospace",
                "Section",
                "Bullet List",
                "Numbered List",
                "Checklist",
                "Toggle Checklist",
                "Quote",
                "Link",
                "Code Block",
                "Horizontal Rule",
            ),
            format.items.map { it.text },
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
            (format.item("Section") as Menu).items.map { it.text },
        )
    }

    @ParameterizedTest
    @CsvSource(
        "Bold,*a*",
        "Italic,_a_",
        "Strikethrough,[.line-through]#a#",
        "Monospace,`a`",
        "Link,link:[a]",
        "Bullet List,* a",
        "Numbered List,. a",
        "Checklist,* [ ] a",
        "Toggle Checklist,* [ ] a",
        "Quote,____¶a¶____",
        "Code Block,----¶a¶----",
    )
    fun `a Format item applies its action`(
        label: String,
        expected: String,
    ) {
        val (menus, target) = menus("⟨a⟩")
        menus.submenu("Format").item(label).fire()
        assertEquals(expected.replace("¶", "\n"), target.plain())
    }

    @Test
    fun `the Horizontal Rule item applies its action`() {
        val (menus, target) = menus("x‸")
        menus.submenu("Format").item("Horizontal Rule").fire()
        assertEquals("x\n\n'''", target.plain())
    }

    @Test
    fun `the Section submenu sets the title, each level and a paragraph`() {
        val (title, titleTarget) = menus("‸h")
        (title.submenu("Format").item("Section") as Menu).item("Document Title").fire()
        assertEquals("= h", titleTarget.plain())
        (1..5).forEach { level ->
            val (menus, target) = menus("‸h")
            (menus.submenu("Format").item("Section") as Menu).item("Section Level $level").fire()
            assertEquals("=".repeat(level + 1) + " h", target.plain(), "level $level")
        }
        val (menus, target) = menus("== ‸h")
        (menus.submenu("Format").item("Section") as Menu).item("Paragraph").fire()
        assertEquals("h", target.plain())
    }

    @Test
    fun `the items show their keys, except the Shortcut+Alt ones on Windows`() {
        val format = menus("‸").first.submenu("Format")
        val section = format.item("Section") as Menu
        assertEquals(AsciidocKeys.BOLD, format.item("Bold").accelerator)
        assertEquals(AsciidocKeys.ITALIC, format.item("Italic").accelerator)
        assertEquals(AsciidocKeys.STRIKETHROUGH, format.item("Strikethrough").accelerator)
        assertEquals(AsciidocKeys.MONOSPACE, format.item("Monospace").accelerator)
        assertEquals(AsciidocKeys.TOGGLE_CHECKLIST, format.item("Toggle Checklist").accelerator)
        assertEquals(AsciidocKeys.LINK, format.item("Link").accelerator)
        assertEquals(AsciidocKeys.section(2), section.item("Section Level 2").accelerator)
        assertEquals(AsciidocKeys.section(0), section.item("Paragraph").accelerator)
        assertNull(section.item("Document Title").accelerator)
        assertNull(format.item("Bullet List").accelerator)

        val onWindows = menus("‸", windows = true).first.submenu("Format")
        assertEquals(AsciidocKeys.BOLD, onWindows.item("Bold").accelerator)
        assertNull(onWindows.item("Link").accelerator)
        assertNull(onWindows.item("Toggle Checklist").accelerator)
        assertNull((onWindows.item("Section") as Menu).item("Section Level 2").accelerator)
    }

    @Test
    fun `a locked or read-only editor gets disabled submenus that say so`() {
        val (menus, _) = menus("‸", RecordingEditor(canApplyEdits = false))
        val labels = menus.items().map { it.text to it.isDisable }
        assertEquals(listOf("Format (not editable)" to true, "Insert (not editable)" to true), labels)
    }

    @Test
    fun `Insert has the admonitions, a source block, a sidebar and an example, and no hidden parts`() {
        val insert = menus("‸").first.submenu("Insert")
        assertEquals(
            listOf("Admonition", "Source Block…", "Sidebar", "Example"),
            insert.items.filter { it !is SeparatorMenuItem }.map { it.text },
        )
        assertEquals(
            listOf("Note", "Tip", "Important", "Warning", "Caution"),
            (insert.item("Admonition") as Menu).items.map { it.text },
        )
    }

    @Test
    fun `an admonition item inserts its block`() {
        Admonition.entries.forEach { kind ->
            val (menus, target) = menus("⟨a⟩")
            ((menus.submenu("Insert").item("Admonition")) as Menu).item(kind.label).fire()
            assertEquals("[${kind.name}]\n====\na\n====", target.plain(), kind.name)
        }
    }

    @Test
    fun `the sidebar and example items insert their blocks`() {
        val (sidebar, sidebarTarget) = menus("⟨a⟩")
        sidebar.submenu("Insert").item("Sidebar").fire()
        assertEquals("****\na\n****", sidebarTarget.plain())
        val (example, exampleTarget) = menus("⟨a⟩")
        example.submenu("Insert").item("Example").fire()
        assertEquals("====\na\n====", exampleTarget.plain())
    }

    @Test
    fun `Source Block asks for the language and inserts nothing when cancelled`() {
        val (menus, target) = menus("⟨a⟩", language = "kotlin")
        menus.submenu("Insert").item("Source Block…").fire()
        assertEquals("[source,kotlin]\n----\na\n----", target.plain())

        val (cancelled, none) = menus("⟨a⟩", language = null)
        cancelled.submenu("Insert").item("Source Block…").fire()
        assertNull(none.change)
    }

    @Test
    fun `the hooks and items of later parts add to Insert after the extension's own`() {
        val images = mutableListOf<ExtensibleCodeEditor>()
        val anchors = mutableListOf<Node>()
        val parts =
            AsciidocEditingParts(
                insertImage = { images += it },
                insertTable = { _, node -> anchors += node },
                insertItems = { listOf(MenuItem("Paste Image…")) },
            )

        val editor = RecordingEditor()
        val plain = menus("‸", editor, parts).first.submenu("Insert")
        assertEquals(
            listOf("Admonition", "Source Block…", "Sidebar", "Example", "Image…", "Table…", "Paste Image…"),
            plain.items.filter { it !is SeparatorMenuItem }.map { it.text },
        )
        plain.item("Image…").fire()
        plain.item("Table…").fire()
        assertEquals(1, images.size, "image hook calls")
        assertSame(editor, images[0])
        assertEquals(1, anchors.size, "table hook calls")
        assertSame(anchor, anchors[0])

        val area = Region()
        menus("‸", RecordingEditor(popupOwner = area), parts)
            .first
            .submenu("Insert")
            .item("Table…")
            .fire()
        assertEquals(2, anchors.size, "table hook calls")
        assertSame(area, anchors[1])
    }

    @Test
    fun `an extension without hooks shows no Image or Table item`() {
        val insert = menus("‸").first.submenu("Insert")
        assertTrue(insert.items.none { it.text == "Image…" || it.text == "Table…" })
        assertFalse(insert.items.isEmpty())
    }
}
