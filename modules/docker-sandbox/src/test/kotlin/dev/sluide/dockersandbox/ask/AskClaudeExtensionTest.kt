package dev.sluide.dockersandbox.ask

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableBooleanValue
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The context menu item Ask Claude adds to code editors, over a fake editor and fake sessions. */
internal class AskClaudeExtensionTest {
    @TempDir
    lateinit var root: Path

    private val f = AskClaudeFixture()
    private val project by lazy { root.resolve("project").createDirectories() }

    private fun editor(
        text: String,
        file: Path? = project.resolve("a.txt"),
        selection: IndexRange = IndexRange(0, 0),
        dirty: Boolean = false,
        projectFolder: Path? = project,
        plainText: Boolean = false,
    ): FakeEditor {
        file?.let {
            it.parent.createDirectories()
            it.writeText(text)
        }
        return FakeEditor(file, text, selection, dirty, projectFolder, plainText).also {
            assertNull(f.askClaude.editorExtension.extend(it))
        }
    }

    /** The one item of the submenu, or `null` while there is no submenu. */
    private fun FakeEditor.item(): MenuItem? {
        val items = items(EditorMenuTarget(0, 0))
        if (items.isEmpty()) return null
        val menu = items.single() as Menu
        assertEquals("Ask Claude", menu.text)
        return menu.items.single()
    }

    @Test
    fun `no submenu while sbx is not found, and it appears once it is, without a new editor`() {
        f.sessions.consoleProblem = "sbx is not installed"
        val editor = editor("x")

        assertNull(editor.item())
        f.sessions.consoleProblem = null

        assertEquals("Explain File", editor.item()?.text)
    }

    @Test
    fun `confidential editors are not extended, so decrypted text never reaches a prompt`() {
        assertFalse(f.askClaude.editorExtension.attachesToConfidential)
    }

    @Test
    fun `the item is Explain Selection with a selection and Explain File without one`() {
        val editor = editor("hello", selection = IndexRange(1, 3))
        assertEquals("Explain Selection", editor.item()?.text)

        editor.selection = IndexRange(2, 2)
        assertEquals("Explain File", editor.item()?.text)
    }

    @Test
    fun `without a running session the folder's problem disables the item and names the reason`() {
        f.sessions.problem = "No folder is open."
        val editor = editor("hello", selection = IndexRange(0, 2))

        assertEquals("Explain Selection (No folder is open.)", editor.item()?.text)
        assertTrue(editor.item()!!.isDisable)
        editor.selection = IndexRange(0, 0)
        assertEquals("Explain File (No folder is open.)", editor.item()?.text)
    }

    @Test
    fun `with a running session the item is enabled although a new one could not start`() {
        f.sessions.problem = "No folder is open."
        f.sessions.addSession(f.ready())
        val item = editor("hello", selection = IndexRange(0, 2)).item()!!

        assertEquals("Explain Selection", item.text)
        assertFalse(item.isDisable)
    }

    @Test
    fun `text over 100 KiB disables the item when the prompt carries it`() {
        val big = "a".repeat(MAX_PROMPT_TEXT + 1)
        // A dirty project file, a file outside the project and an unsaved text carry the text, selection or not.
        val dirty = editor(big, dirty = true)
        val outside = editor(big, file = root.resolve("outside.txt"))
        val unsaved = editor(big, file = null)
        for ((label, editor) in listOf("dirty" to dirty, "outside" to outside, "no file" to unsaved)) {
            val item = editor.item()!!
            assertEquals("Explain File (larger than 100 KiB)", item.text, label)
            assertTrue(item.isDisable, label)
        }
        outside.selection = IndexRange(0, 10)
        assertEquals("Explain Selection", outside.item()?.text, "the selection is measured, not the file")
        assertFalse(outside.item()!!.isDisable)
        outside.selection = IndexRange(0, MAX_PROMPT_TEXT + 1)
        assertEquals("Explain Selection (larger than 100 KiB)", outside.item()?.text)

        // Exactly 100 KiB is allowed.
        val exact = editor("a".repeat(MAX_PROMPT_TEXT), file = root.resolve("exact.txt"))
        assertEquals("Explain File", exact.item()?.text)
    }

    @Test
    fun `a saved project file of any size is only referenced, so it has no limit`() {
        val clean = editor("a".repeat(200 * 1024))

        assertEquals("Explain File", clean.item()?.text)
        assertFalse(clean.item()!!.isDisable)
    }

    @Test
    fun `Explain Selection sends the referencing prompt of the selection to a new session`() {
        f.sessions.started = { f.ready() }
        val editor = editor("one\ntwo\nthree", selection = IndexRange(5, 7))

        editor.item()!!.fire()
        f.quietPasses()

        val prompt = "Explain what the code in a.txt, line 2 (columns 2-3), does and why it exists."
        assertEquals(
            listOf(prompt),
            f.sessions.programs.values
                .single()
                .pastes,
        )
        assertEquals(
            project,
            f.sessions.opened
                .single()
                .second,
        )
    }

    @Test
    fun `Explain File of a saved project file names the file`() {
        f.sessions.started = { f.ready() }

        editor("one").item()!!.fire()
        f.quietPasses()

        assertEquals(
            listOf("Explain what a.txt does and why it exists."),
            f.sessions.programs.values
                .single()
                .pastes,
        )
    }

    @ParameterizedTest
    @CsvSource(
        "notes.txt, true",
        "README.md, false",
        "Guide.MARKDOWN, false",
        "guide.adoc, false",
        "Guide.ASCIIDOC, false",
    )
    fun `a plain-text, Markdown or AsciiDoc file is asked about as text`(
        name: String,
        plainText: Boolean,
    ) {
        f.sessions.started = { f.ready() }

        editor("one", project.resolve(name), plainText = plainText).item()!!.fire()
        f.quietPasses()

        assertEquals(
            listOf("Explain what $name says and what it is for."),
            f.sessions.programs.values
                .single()
                .pastes,
        )
    }

    @Test
    fun `unsaved text goes into the prompt, as the editor shows it`() {
        f.sessions.started = { f.ready() }
        val editor = editor("saved", dirty = true)
        editor.text = "edited text"
        editor.selection = IndexRange(7, 11)

        editor.item()!!.fire()
        f.quietPasses()

        val expected =
            ExplainPrompt.of(explainSource(project.resolve("a.txt"), project, true, "edited text", 7, 11))
        assertEquals(
            listOf(expected),
            f.sessions.programs.values
                .single()
                .pastes,
        )
        assertTrue(expected.endsWith("\n\ntext"), expected)
    }

    private class FakeEditor(
        path: Path?,
        override var text: String,
        override var selection: IndexRange,
        dirty: Boolean,
        private val folder: Path?,
        override val plainText: Boolean,
    ) : ExtensibleCodeEditor {
        lateinit var items: (EditorMenuTarget) -> List<MenuItem>

        override val file: ObservableValue<Path> = SimpleObjectProperty<Path>().apply { value = path }
        override val dirty: ObservableBooleanValue = SimpleBooleanProperty(dirty)
        override val lineCount get() = text.split("\n").size
        override val shownLines: IntRange = IntRange.EMPTY
        override val host =
            object : FileViewHost {
                override fun openFile(file: Path) = false

                override fun openWebPage(uri: URI) {}

                override val projectFolder: Path? get() = folder
            }

        override fun lineText(line: Int) = text.split("\n")[line]

        override fun onShownLinesChanged(action: () -> Unit) = Subscription {}

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {
            this.items = items
        }

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) = Unit

        override fun refreshGutter() = Unit
    }
}
