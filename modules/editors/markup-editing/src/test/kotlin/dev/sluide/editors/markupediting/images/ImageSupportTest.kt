package dev.sluide.editors.markupediting.images

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.parseMarked
import dev.sluide.projectdata.ProjectDataStore
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The decisions of the image features over an editor that records, with every seam faked. */
class ImageSupportTest {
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
    private val clock = Clock.fixed(Instant.parse("2026-12-07T10:20:30Z"), ZoneOffset.UTC)

    @BeforeEach
    fun setUp() {
        project = Files.createDirectories(dir.resolve("proj"))
        folders = RememberedImageFolder(ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()))
    }

    private fun support(
        projectFolder: Path? = project,
        limit: Int = IMAGE_LIMIT,
    ) = ImageSupport(
        { projectFolder },
        folders,
        dialogs,
        background,
        clipboard,
        clock,
        chooser.popup,
        limit,
        saves,
    )

    private fun editor(
        marked: String = "text ‸",
        file: Path = project.resolve("docs/README.md"),
        canApplyEdits: Boolean = true,
    ): RecordingEditor {
        Files.createDirectories(file.parent)
        return RecordingEditor(file, canApplyEdits = canApplyEdits).also {
            val parsed = parseMarked(marked)
            it.text = parsed.text
            it.selection = parsed.selection
        }
    }

    private fun RecordingEditor.insertedText() =
        applied
            .single()
            .first
            .single()
            .text

    private fun target(
        name: String,
        folder: Path,
    ) {
        dialogs.target = { _, _ -> PasteTarget(name, folder) }
    }

    // --- the paste handler

    @Test
    fun `text with an image is left to the editor, an image alone opens the dialog`() {
        val editor = editor()
        support().attach(editor, syntax)
        val handler = editor.pastes.single().item
        clipboard.text = true
        clipboard.image = true
        assertFalse(handler.paste())
        assertTrue(dialogs.asked.isEmpty())

        clipboard.text = false
        assertTrue(handler.paste())
        assertEquals(1, dialogs.asked.size)
    }

    @Test
    fun `without an image nothing is handled, and Paste is offered without text while there is an image`() {
        val editor = editor()
        support().attach(editor, syntax)
        val handler = editor.pastes.single().item
        assertFalse(handler.paste())
        assertFalse(handler.canPasteWithoutText())
        clipboard.image = true
        assertTrue(handler.canPasteWithoutText())
        assertTrue(dialogs.asked.isEmpty())
    }

    @Test
    fun `a read-only editor handles no paste`() {
        val editor = editor(canApplyEdits = false)
        support().attach(editor, syntax)
        clipboard.image = true
        assertFalse(
            editor.pastes
                .single()
                .item
                .paste(),
        )
        assertTrue(dialogs.asked.isEmpty())
    }

    // --- the paste dialog and the save

    @Test
    fun `the dialog starts with the stamped name and the document's folder`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        editor.pastes
            .single()
            .item
            .paste()

        val defaults = dialogs.asked.single()
        assertEquals("pasted-2026-12-07-102030.png", defaults.name)
        assertEquals(project.resolve("docs"), defaults.folder)
        assertEquals(project, defaults.projectFolder)
    }

    @Test
    fun `the dialog starts with the folder remembered for the project`() {
        folders.remember(project, project.resolve("assets/img"))
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        editor.pastes
            .single()
            .item
            .paste()
        assertEquals(project.resolve("assets/img"), dialogs.asked.single().folder)
    }

    @Test
    fun `outside any project the document's folder is the default and there is no project base`() {
        val outside = editor(file = dir.resolve("loose/note.md"))
        support(projectFolder = project).attach(outside, syntax)
        clipboard.image = true
        outside.pastes
            .single()
            .item
            .paste()
        assertEquals(dir.resolve("loose"), dialogs.asked.single().folder)
        assertNull(dialogs.asked.single().projectFolder)

        dialogs.asked.clear()
        val noProject = editor(file = dir.resolve("loose2/note.md"))
        support(projectFolder = null).attach(noProject, syntax)
        noProject.pastes
            .single()
            .item
            .paste()
        assertNull(dialogs.asked.single().projectFolder)
    }

    @Test
    fun `the dialog's check resolves the folder against the project`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        var result: TargetResult? = null
        dialogs.target = { _, resolve ->
            result = resolve("shot", "assets")
            null
        }
        editor.pastes
            .single()
            .item
            .paste()
        assertEquals(project.resolve("assets"), (result as TargetResult.Valid).target.folder)
    }

    @Test
    fun `a confirmed target writes the png, replaces the selection with the link and remembers the folder`() {
        val editor = editor("see ⟨this⟩ now")
        support().attach(editor, syntax)
        clipboard.image = true
        val folder = project.resolve("assets")
        target("shot.png", folder)

        assertTrue(
            editor.pastes
                .single()
                .item
                .paste(),
        )

        assertTrue(Files.size(folder.resolve("shot.png")) > 0)
        val (edits, selection) = editor.applied.single()
        assertEquals(listOf(OffsetEdit(4, 8, "![shot](../assets/shot.png)")), edits)
        assertEquals(IndexRange(4 + 27, 4 + 27), selection)
        assertEquals(folder, folders.recall(project))
        assertEquals(listOf("Saving pasted image"), saves.names)
        assertTrue(background.names.isEmpty(), "a save does not wait behind the scans")
    }

    @Test
    fun `a cancelled dialog writes and inserts nothing`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        dialogs.target = { _, _ -> null }
        assertTrue(
            editor.pastes
                .single()
                .item
                .paste(),
        )
        assertTrue(editor.applied.isEmpty())
        assertTrue(saves.names.isEmpty())
        assertNull(folders.recall(project))
    }

    @Test
    fun `an unreadable clipboard image is an error message and no dialog`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        clipboard.unreadable = true
        assertTrue(
            editor.pastes
                .single()
                .item
                .paste(),
        )
        assertEquals(listOf("The clipboard image could not be read."), dialogs.errors)
        assertTrue(dialogs.asked.isEmpty())
    }

    @Test
    fun `a name taken meanwhile is an error message, the file stays and nothing is inserted`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        val folder = Files.createDirectories(project.resolve("assets"))
        dialogs.target = { _, _ ->
            Files.writeString(folder.resolve("shot.png"), "mine")
            PasteTarget("shot.png", folder)
        }
        editor.pastes
            .single()
            .item
            .paste()
        assertEquals("mine", Files.readString(folder.resolve("shot.png")))
        assertEquals(1, dialogs.errors.size)
        assertTrue(dialogs.errors.single().contains("already exists"))
        assertTrue(editor.applied.isEmpty())
        assertNull(folders.recall(project))
    }

    @Test
    fun `nothing is inserted into an editor that closed while the image was written`() {
        val editor = editor()
        val handle = support().attach(editor, syntax)
        clipboard.image = true
        target("shot.png", project)
        saves.hold = true
        editor.pastes
            .single()
            .item
            .paste()
        handle.close()
        saves.flush()
        assertTrue(editor.applied.isEmpty())
    }

    @Test
    fun `an editor that became read-only while the image was written gets no link`() {
        val editor = editor()
        support().attach(editor, syntax)
        clipboard.image = true
        target("shot.png", project)
        saves.hold = true
        editor.pastes
            .single()
            .item
            .paste()
        editor.canApplyEdits = false
        saves.flush()
        assertTrue(editor.applied.isEmpty())
    }

    // --- Insert > Paste Image...

    @Test
    fun `Paste Image is in the Insert menu only while the clipboard has an image`() {
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        assertTrue(support.insertItems(editor).isEmpty())
        clipboard.image = true
        val item = support.insertItems(editor).single()
        assertEquals("Paste Image…", item.text)
        assertFalse(item.isDisable)
    }

    @Test
    fun `Paste Image is disabled while the editor is read-only`() {
        val editor = editor(canApplyEdits = false)
        val support = support()
        support.attach(editor, syntax)
        clipboard.image = true
        assertTrue(support.insertItems(editor).single().isDisable)
    }

    @Test
    fun `Paste Image takes the image although text is on the clipboard too`() {
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        clipboard.image = true
        clipboard.text = true
        target("both.png", project)
        support.insertItems(editor).single().fire()
        assertEquals("![both](../both.png)", editor.insertedText())
    }

    // --- Insert Image...

    private fun touch(relative: String) {
        val file = project.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, "x")
    }

    @Test
    fun `the chooser lists Browse first, then the project's images nearest first`() {
        touch("docs/a.png")
        touch("logo.png")
        touch("notes.txt")
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)

        support.insertImage(editor)

        val call = chooser.calls.single()
        assertEquals(listOf("Browse…", "a.png", "../logo.png"), call.choices.map { it.label })
        assertEquals(listOf("Choose a file on disk", ".", ".."), call.choices.map { it.detail })
        assertEquals(listOf("Scanning images"), background.names)
    }

    @Test
    fun `choosing an image inserts its link at the selection`() {
        touch("docs/img/a.png")
        val editor = editor("see ⟨x⟩")
        val support = support()
        support.attach(editor, syntax)
        support.insertImage(editor)

        chooser.calls.single().onChoose(1)

        assertEquals(listOf(OffsetEdit(4, 5, "![a](img/a.png)")), editor.applied.single().first)
        assertEquals(IndexRange(19, 19), editor.applied.single().second)
    }

    @Test
    fun `an image chosen on a line of its own is a block image, one beside text an inline one`() {
        touch("docs/a.png")
        val support = support()
        for (marked in listOf("a\n ⟨x⟩ \nb", "see ⟨x⟩")) {
            val editor = editor(marked)
            support.attach(editor, syntax)
            support.insertImage(editor)
            chooser.calls.last().onChoose(1)
        }

        assertEquals(listOf(true, false), syntax.blocks)
        assertEquals("image a ${project.resolve("docs/a.png")} ${project.resolve("docs")} true", syntax.calls.first())
    }

    @Test
    fun `Browse opens the file chooser in the document's folder and inserts the chosen file`() {
        val picked = dir.resolve("elsewhere/my pic.png")
        dialogs.file = picked
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        support.insertImage(editor)

        chooser.calls.single().onChoose(0)

        assertEquals(listOf(project.resolve("docs")), dialogs.browsed)
        assertEquals("![my pic](../../elsewhere/my pic.png)", editor.insertedText())
    }

    @Test
    fun `a cancelled file chooser inserts nothing`() {
        val editor = editor()
        val support = support()
        support.attach(editor, syntax)
        support.insertImage(editor)
        chooser.calls.single().onChoose(0)
        assertTrue(editor.applied.isEmpty())
    }

    @Test
    fun `the scan covers the project, or the document's folder for a file outside it`() {
        touch("top.png")
        Files.createDirectories(dir.resolve("loose"))
        Files.writeString(dir.resolve("loose/near.png"), "x")
        Files.writeString(dir.resolve("far.png"), "x")

        val inside = editor()
        val support = support()
        support.attach(inside, syntax)
        support.insertImage(inside)
        assertEquals(
            listOf("Browse…", "../top.png"),
            chooser.calls
                .last()
                .choices
                .map { it.label },
        )

        val outside = editor(file = dir.resolve("loose/note.md"))
        support.attach(outside, syntax)
        support.insertImage(outside)
        assertEquals(
            listOf("Browse…", "near.png"),
            chooser.calls
                .last()
                .choices
                .map { it.label },
        )
    }

    @Test
    fun `a capped scan says so in the placeholder`() {
        repeat(3) { touch("p$it.png") }
        val editor = editor()
        val support = support(limit = 2)
        support.attach(editor, syntax)
        support.insertImage(editor)
        assertTrue(
            chooser.calls
                .single()
                .placeholder
                .contains("First 2 images"),
            chooser.calls.single().placeholder,
        )
        assertEquals(
            3,
            chooser.calls
                .single()
                .choices.size,
        )

        val all = support(limit = 5)
        all.attach(editor, syntax)
        all.insertImage(editor)
        assertFalse(
            chooser.calls
                .last()
                .placeholder
                .contains("First"),
        )
    }

    @Test
    fun `the placeholder names the default limit with its thousands separator`() {
        val editor = editor()
        val support = support(limit = IMAGE_LIMIT)
        support.attach(editor, syntax)
        touch("a.png")
        support.insertImage(editor)
        assertFalse(
            chooser.calls
                .single()
                .placeholder
                .contains("First"),
        )
        assertEquals("No image matches", chooser.calls.single().placeholder)
        assertEquals("First 10,000 images: none matches", cappedPlaceholder(IMAGE_LIMIT))
    }

    @Test
    fun `a read-only editor opens nothing, and a closed one drops the scan's result`() {
        val readOnly = editor(canApplyEdits = false)
        val support = support()
        support.attach(readOnly, syntax)
        support.insertImage(readOnly)
        assertTrue(chooser.calls.isEmpty())
        assertTrue(background.names.isEmpty())

        val editor = editor()
        val handle = support.attach(editor, syntax)
        background.hold = true
        support.insertImage(editor)
        handle.close()
        background.flush()
        assertTrue(chooser.calls.isEmpty())
    }

    @Test
    fun `an editor that is no longer attached opens nothing`() {
        val editor = editor()
        val support = support()
        support.insertImage(editor)
        assertTrue(chooser.calls.isEmpty())
        assertTrue(support.insertItems(editor).isEmpty())
    }

    // --- drops

    @Test
    fun `a drop inserts the links at the offset and puts the caret behind them`() {
        val editor = editor("ab‸cd")
        support().attach(editor, syntax)
        val folder = Files.createDirectories(project.resolve("docs/sub"))
        val image = project.resolve("docs/pic.png")
        val handler = editor.drops.single().item

        assertTrue(handler(listOf(image, folder, project.resolve("docs/x y.pdf")), 2))

        val (edits, selection) = editor.applied.single()
        val expected = "![pic](pic.png)\n[sub](sub/)\n[x y.pdf](x y.pdf)"
        assertEquals(listOf(OffsetEdit(2, 2, expected)), edits)
        assertEquals(IndexRange(2 + expected.length, 2 + expected.length), selection)
    }

    @Test
    fun `images dropped on a blank line are block images, dropped beside text inline ones`() {
        val image = project.resolve("docs/pic.png")
        for (marked in listOf("a\n‸\nb", "ab‸cd")) {
            val editor = editor(marked)
            support().attach(editor, syntax)
            editor.drops.single().item(listOf(image), parseMarked(marked).selection.start)
        }

        assertEquals(listOf(true, false), syntax.blocks)
    }

    @Test
    fun `a drop is not handled by a read-only editor or without files`() {
        val readOnly = editor(canApplyEdits = false)
        support().attach(readOnly, syntax)
        assertFalse(readOnly.drops.single().item(listOf(project.resolve("a.png")), 0))
        assertTrue(readOnly.applied.isEmpty())

        val editor = editor()
        support().attach(editor, syntax)
        assertFalse(editor.drops.single().item(emptyList(), 0))
    }

    @Test
    fun `a drop the editor refuses is not handled`() {
        val editor = editor()
        editor.takesEdits = false
        support().attach(editor, syntax)
        assertFalse(editor.drops.single().item(listOf(project.resolve("a.png")), 0))
    }

    // --- lifecycle

    @Test
    fun `closing the handle removes the paste and drop handlers`() {
        val editor = editor()
        val handle = support().attach(editor, syntax)
        handle.close()
        assertTrue(editor.pastes.single().closed)
        assertTrue(editor.drops.single().closed)
    }
}
