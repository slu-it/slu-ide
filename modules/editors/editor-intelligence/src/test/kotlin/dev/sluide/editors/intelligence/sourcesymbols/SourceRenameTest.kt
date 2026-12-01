package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.rename.FakeRenameView
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Rename over a fake symbol source: the field at the name with the source's name check, the edits applied once with the
 * caret in the new name, a refusal, a failure, a read-only editor and a text changed while the field showed or the
 * source worked. The source's thread and the way back are queues run by hand.
 */
class SourceRenameTest {
    private val file = Path.of("/p/a.yml")
    private val editor = FakeCodeEditor(file, "a: &x 1\nb: *x\n")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val source = FakeSymbolSource()
    private val symbols = SymbolEditor(editor, source, tasks::addLast, dispatched::addLast) { _, _ -> }
    private val view = FakeRenameView()
    private val rename = SourceRename(editor, symbols, view)

    /** The edits of renaming `x` to `yy` in the text above. */
    private val edits = listOf(OffsetEdit(4, 5, "yy"), OffsetEdit(12, 13, "yy"))

    /** Runs the source's work and what it hands back until both queues are empty. */
    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    /** Opens the field on the alias with the caret at its end. */
    private fun opened() {
        editor.caret = 13
        rename.start(13)
        settle()
    }

    @Test
    fun `the field opens at the symbol's name with its name and checks a changed name with the source`() {
        source.nameErrorOf = { "bad: [$it]" }
        opened()

        assertEquals(12 until 13 to "x", view.asked)
        val check = checkNotNull(view.check)
        assertEquals("bad: [y]", check(" y "), "the name as it is used: trimmed")
        assertEquals("bad: []", check("  "), "an empty name is the source's to refuse")
        assertNull(check("x"), "the unchanged name renames nothing, so nothing to refuse")
        assertEquals(listOf(FakeSymbolSource.Asked(file, editor.text, 13)), source.asked)
    }

    @Test
    fun `Enter has the source rename on the snapshot and applies its edits as one step with the caret in the name`() {
        source.renameAnswer = SourceRenameResult.Edits(edits)
        val text = editor.text
        opened()
        view.answer(" yy ")
        assertEquals(emptyList(), editor.appliedEdits, "not before the source answered")
        settle()

        assertEquals(listOf(Triple(text, FakeSymbolSource.ALIAS, "yy")), source.renamed)
        assertEquals(listOf(edits), editor.appliedEdits)
        assertEquals("a: &yy 1\nb: *yy\n", editor.text)
        assertEquals(14, editor.caretMoves.last(), "the caret one into the new name, as it was in the old")
        assertEquals(emptyList(), view.notes)
    }

    @Test
    fun `a refusal is noted at the name and changes nothing`() {
        source.renameAnswer = SourceRenameResult.Refused("&yy already exists in this document.")
        opened()
        view.answer("yy")
        settle()

        assertEquals(listOf(12 to "&yy already exists in this document."), view.notes)
        assertEquals(emptyList(), editor.appliedEdits)
    }

    @Test
    fun `a failing source is noted at the name and logged with the exception's class, not its message`() {
        opened()
        source.failing = true
        LogCapture(SourceRename::class.java.name).use { log ->
            view.answer("yy")
            settle()

            assertEquals(listOf(12 to "Rename failed."), view.notes)
            val message = log.messages().single()
            assertTrue("java.lang.IllegalStateException" in message, message)
            assertFalse("secret" in message, "the message may quote the text")
        }
    }

    @Test
    fun `a caret at the start of the old name ends at the start of the new one`() {
        source.renameAnswer = SourceRenameResult.Edits(edits)
        editor.caret = 12
        rename.start(12)
        settle()
        view.answer("yy")
        settle()

        assertEquals(13, editor.caretMoves.last())
    }

    @Test
    fun `the unchanged or an empty name renames nothing`() {
        opened()
        view.answer("x")
        view.answer(" ")
        settle()

        assertEquals(emptyList(), source.renamed)
        assertEquals(emptyList(), view.notes)
    }

    @Test
    fun `no symbol, or one the source cannot rename, notes Cannot rename this at the offset without the field`() {
        rename.start(9)
        settle()
        source.answer = { FakeSymbolSource.ALIAS.copy(renamable = false) }
        rename.start(13)
        settle()

        assertEquals(listOf(9 to "Cannot rename this", 13 to "Cannot rename this"), view.notes)
        assertEquals(0, view.askCount)
    }

    @Test
    fun `a read-only editor notes so at once without asking the source`() {
        editor.editable = false
        rename.start(13)
        settle()

        assertEquals(listOf(13 to "The file is read-only."), view.notes)
        assertEquals(emptyList(), source.asked)
    }

    @Test
    fun `edits the editor refuses when they arrive are noted as read-only, the caret stays`() {
        source.renameAnswer = SourceRenameResult.Edits(edits)
        opened()
        editor.editable = false
        view.answer("yy")
        settle()

        assertEquals(listOf(12 to "The file is read-only."), view.notes)
        assertEquals(emptyList(), editor.caretMoves)
    }

    @Test
    fun `a text changed while the field showed notes so and asks the source nothing`() {
        opened()
        editor.edit(0, 0, " ")
        view.answer("yy")
        settle()

        assertEquals(listOf(12 to "The text changed. Rename again."), view.notes)
        assertEquals(emptyList(), source.renamed)
    }

    @Test
    fun `a text changed while the source renamed notes so and applies nothing`() {
        source.renameAnswer = SourceRenameResult.Edits(edits)
        opened()
        view.answer("yy")
        tasks.removeFirstOrNull()?.run()
        editor.edit(0, 0, " ")
        settle()

        assertEquals(listOf(12 to "The text changed. Rename again."), view.notes)
        assertEquals(emptyList(), editor.appliedEdits)
    }

    @Test
    fun `a symbol found for a text that changed meanwhile opens no field, and a new start drops the one on its way`() {
        rename.start(13)
        editor.edit(14, 14, "")
        settle()
        assertEquals(0, view.askCount)

        rename.start(13)
        rename.start(4)
        settle()
        assertEquals(1, view.askCount)
        assertEquals(4 until 5 to "x", view.asked)
    }

    @Test
    fun `closing drops the question on its way and closes the view`() {
        rename.start(13)
        rename.close()
        settle()

        assertEquals(0, view.askCount)
        assertTrue(view.closed)
    }
}
