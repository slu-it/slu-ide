package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.parseMarked
import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The timing and lifecycle of the image features: pending work, closing, the second request, the saves apart. */
class ImageSupportFlowsTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var project: Path
    private lateinit var folders: RememberedImageFolder
    private val clipboard = FakeClipboard()
    private val dialogs = FakeDialogs()
    private val background = FakeBackground()
    private val saves = FakeBackground()
    private val chooser = FakeChooser()
    private val syntax = TestLinkSyntax()

    @BeforeEach
    fun setUp() {
        project = Files.createDirectories(dir.resolve("proj"))
        folders = RememberedImageFolder(ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()))
    }

    private fun support(projectFolder: Path? = project) =
        ImageSupport(
            { projectFolder },
            folders,
            dialogs,
            background,
            clipboard,
            chooser = chooser.popup,
            saves = saves,
        )

    private fun editor(file: Path = project.resolve("docs/README.md")): RecordingEditor {
        Files.createDirectories(file.parent)
        return RecordingEditor(file).also {
            val parsed = parseMarked("text ‸")
            it.text = parsed.text
            it.selection = parsed.selection
        }
    }

    private fun touch(relative: String) {
        val file = project.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, "x")
    }

    private fun RecordingEditor.paste() =
        pastes
            .single()
            .item
            .paste()

    // --- Insert Image: one scan at a time, ended with the editor

    @Test
    fun `a second Insert Image while the scan runs does nothing, a later one scans again`() {
        touch("a.png")
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        background.hold = true

        support.insertImage(editor)
        support.insertImage(editor)
        assertEquals(1, background.names.size)
        background.flush()
        assertEquals(1, chooser.calls.size)

        support.insertImage(editor)
        assertEquals(2, background.names.size)
    }

    @Test
    fun `a scan of an editor that closed meanwhile ends at once`() {
        repeat(3) { touch("p$it.png") }
        val editor = editor()
        val support = support()
        val handle = support.attach(editor, syntax)
        background.hold = true
        support.insertImage(editor)

        handle.close()
        background.flush()

        assertEquals(emptyList(), assertIs<ImageScan>(background.results.single()).files)
        assertTrue(chooser.calls.isEmpty())
    }

    @Test
    fun `a scan of a live editor finds the images`() {
        repeat(3) { touch("p$it.png") }
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)

        support.insertImage(editor)

        assertEquals(3, assertIs<ImageScan>(background.results.single()).files.size)
    }

    // --- pasting: where it saves, what happens to a result nobody can take

    @Test
    fun `without a project the dialog's folder text is relative to the document's folder, and nothing is remembered`() {
        val editor = editor(dir.resolve("loose2/note.md"))
        support(projectFolder = null).attach(editor, syntax)
        clipboard.image = true
        var result: TargetResult? = null
        dialogs.target = { _, resolve ->
            result = resolve("shot", "img")
            PasteTarget("shot.png", dir.resolve("loose2/img"))
        }

        assertTrue(editor.paste())

        assertEquals(dir.resolve("loose2/img"), assertIs<TargetResult.Valid>(result).target.folder)
        assertEquals(
            "![shot](img/shot.png)",
            editor.applied
                .single()
                .first
                .single()
                .text,
        )
        assertNull(folders.recall(project))
        assertNull(folders.recall(dir.resolve("loose2")))
    }

    @Test
    fun `a saved image of an editor that closed meanwhile is announced with its path`() {
        val editor = editor()
        val handle = support().attach(editor, syntax)
        clipboard.image = true
        val folder = project.resolve("assets")
        dialogs.target = { _, _ -> PasteTarget("shot.png", folder) }
        saves.hold = true
        editor.paste()

        handle.close()
        saves.flush()

        assertTrue(Files.exists(folder.resolve("shot.png")))
        assertEquals(listOf("The image was saved as ${folder.resolve("shot.png")}, without a link."), dialogs.infos)
        assertTrue(editor.applied.isEmpty())
        assertTrue(dialogs.errors.isEmpty())
    }

    @Test
    fun `a saved image of an editor that became read-only meanwhile is announced too`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        dialogs.target = { _, _ -> PasteTarget("shot.png", project) }
        saves.hold = true
        editor.paste()

        editor.canApplyEdits = false
        saves.flush()

        assertEquals(1, dialogs.infos.size)
        assertTrue(editor.applied.isEmpty())
    }

    @Test
    fun `a failed save of a closed editor shows nothing, of an open one an error`() {
        val folder = Files.createDirectories(project.resolve("assets"))
        val closedEditor = editor()
        val handle = support().attach(closedEditor, syntax)
        clipboard.image = true
        dialogs.target = { _, _ ->
            Files.writeString(folder.resolve("shot.png"), "mine")
            PasteTarget("shot.png", folder)
        }
        saves.hold = true
        closedEditor.paste()
        handle.close()
        saves.flush()
        assertTrue(dialogs.errors.isEmpty())
        assertTrue(dialogs.infos.isEmpty())

        val open = editor(project.resolve("other/README.md"))
        support().attach(open, syntax)
        saves.hold = false
        open.paste()
        assertEquals(1, dialogs.errors.size)
    }

    // --- Insert > Paste Image...: the item acts on what is true when it is taken

    @Test
    fun `the Paste Image item does nothing once its editor closed`() {
        val editor = editor()
        val support = support()
        val handle = support.attach(editor, syntax)
        clipboard.image = true
        val item = support.insertItems(editor).single()

        handle.close()
        item.fire()

        assertTrue(dialogs.asked.isEmpty())
    }

    @Test
    fun `the Paste Image item does nothing when the image left the clipboard meanwhile`() {
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        clipboard.image = true
        val item = support.insertItems(editor).single()

        clipboard.image = false
        item.fire()

        assertTrue(dialogs.asked.isEmpty())
    }

    @Test
    fun `a closed or never attached editor has no Paste Image item although an image is on the clipboard`() {
        val editor = editor()
        val support = support()
        clipboard.image = true
        assertTrue(support.insertItems(editor).isEmpty())

        val handle = support.attach(editor, syntax)
        assertFalse(support.insertItems(editor).isEmpty())
        handle.close()
        assertTrue(support.insertItems(editor).isEmpty())
    }

    @Test
    fun `a cancelled scan stops its walk and shows no chooser`() {
        repeat(3) { touch("p$it.png") }
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        background.cancelled = true

        support.insertImage(editor)

        assertEquals(emptyList(), assertIs<ImageScan>(background.results.single()).files)
        assertTrue(chooser.calls.isEmpty())
    }

    @Test
    fun `a row chosen after the editor became read-only or closed inserts nothing`() {
        touch("a.png")
        val readOnly = editor()
        val support = support()
        support.attach(readOnly, syntax)
        support.insertImage(readOnly)
        readOnly.canApplyEdits = false
        chooser.calls.single().onChoose(1)
        assertTrue(readOnly.applied.isEmpty())

        val closing = editor(project.resolve("other/README.md"))
        val handle = support.attach(closing, syntax)
        support.insertImage(closing)
        handle.close()
        chooser.calls.last().onChoose(1)
        assertTrue(closing.applied.isEmpty())
    }

    @Test
    fun `a second Insert Image after the scan ended but before its result is shown is still ignored`() {
        touch("a.png")
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        background.holdDone = true

        support.insertImage(editor)
        support.insertImage(editor)
        assertEquals(1, background.names.size)
        background.flush()
        assertEquals(1, chooser.calls.size)

        support.insertImage(editor)
        assertEquals(2, background.names.size)
    }

    @Test
    fun `a cancelled scan lets the next Insert Image scan again`() {
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        background.cancelled = true
        support.insertImage(editor)
        background.cancelled = false

        support.insertImage(editor)

        assertEquals(2, background.names.size)
        assertEquals(1, chooser.calls.size)
    }

    @Test
    fun `an editor whose text area is not in a scene has no owner window for its dialogs`() {
        val file = project.resolve("docs/README.md")
        Files.createDirectories(file.parent)
        val editor = RecordingEditor(file, popupOwner = javafx.scene.Group())
        val support = support()
        support.attach(editor, syntax)
        clipboard.image = true
        clipboard.unreadable = true

        editor.paste()

        assertEquals(1, dialogs.errors.size)
        assertNull(dialogs.owners.single())
    }
}
