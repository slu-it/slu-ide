package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * One editor's questions to a fake symbol source: the snapshot asked on, the answer back on the FX thread, an answer
 * dropped once the text changed, the file was renamed, the handle or the editor closed, a failing source, the rename's
 * way there and back, and a jump recorded in the history. The source's thread and the way back are queues run by hand.
 */
class SymbolEditorTest {
    private val file = Path.of("/p/a.yml")
    private val editor = FakeCodeEditor(file, "a: &x 1\nb: *x\n")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val source = FakeSymbolSource()
    private val records = mutableListOf<Pair<SourcePosition, SourcePosition>>()
    private val symbols =
        SymbolEditor(editor, source, tasks::addLast, dispatched::addLast) { from, to ->
            records +=
                from to to
        }

    /** What [SymbolEditor.ask] handed back, in order. */
    private val answers = mutableListOf<Pair<SymbolSnapshot, SourceSymbol?>>()

    private fun ask(offset: Int) = symbols.ask(offset) { snapshot, symbol -> answers += snapshot to symbol }

    /** Runs the source's work and what it hands back until both queues are empty. */
    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    @Test
    fun `a question asks the source on a snapshot off the FX thread and hands its answer back`() {
        ask(13)
        assertEquals(emptyList(), source.asked, "not on the FX thread")
        settle()

        assertEquals(listOf(FakeSymbolSource.Asked(file, editor.text, 13)), source.asked)
        val (snapshot, symbol) = answers.single()
        assertEquals(FakeSymbolSource.ALIAS, symbol)
        assertEquals(listOf(file, editor.text), listOf(snapshot.file, snapshot.text))
        assertTrue(symbols.current(snapshot))
        assertEquals(listOf(false), source.cancelledWhenAnswering, "nothing cancelled it")
    }

    @Test
    fun `an answer for a text that changed meanwhile is dropped, and the source sees it cancelled`() {
        ask(13)
        editor.edit(0, 0, " ")
        settle()

        assertEquals(emptyList(), answers)
        assertEquals(listOf(true), source.cancelledWhenAnswering)
    }

    @Test
    fun `an answer that arrives after the text changed is dropped`() {
        ask(13)
        tasks.removeFirst().run()
        editor.edit(0, 0, " ")
        settle()

        assertEquals(emptyList(), answers)
    }

    @Test
    fun `a snapshot is no longer current once the text changed or the file was renamed`() {
        ask(13)
        settle()
        val first = answers.single().first
        symbols.fileChanged()
        assertFalse(symbols.current(first))

        ask(13)
        settle()
        val second = answers.last().first
        assertTrue(symbols.current(second))
        editor.edit(0, 0, " ")
        assertFalse(symbols.current(second))
    }

    @Test
    fun `a rename of the file drops the answer on its way`() {
        ask(13)
        symbols.fileChanged()
        settle()

        assertEquals(emptyList(), answers)
        assertEquals(listOf(true), source.cancelledWhenAnswering)
    }

    @Test
    fun `closing the question's handle drops its answer, not the others'`() {
        val first = ask(13)
        ask(4)
        first.close()
        settle()

        assertEquals(listOf(FakeSymbolSource.DEFINITION), answers.map { it.second })
        assertEquals(listOf(true, false), source.cancelledWhenAnswering)
    }

    @Test
    fun `closing the editor's symbols drops every answer on its way and stops following the text`() {
        ask(13)
        ask(4)
        symbols.close()
        settle()

        assertEquals(emptyList(), answers)
        assertEquals(listOf(true, true), source.cancelledWhenAnswering)
        assertEquals(0, editor.subscribed)
    }

    @Test
    fun `a failing source answers no symbol, logged without its message`() {
        source.failing = true
        LogCapture(SymbolEditor::class.java.name).use { log ->
            ask(13)
            settle()

            assertEquals(listOf(null), answers.map { it.second })
            assertEquals(1, log.messages().size)
            assertFalse("secret" in log.messages().single(), "the message may quote the text")
            assertTrue("java.lang.IllegalStateException" in log.messages().single(), "the exception's class")
        }
    }

    @Test
    fun `a rename asks the source off the FX thread on the snapshot and hands back its result or failure`() {
        ask(13)
        settle()
        val (snapshot, symbol) = answers.single()
        editor.edit(0, 0, " ")
        val results = mutableListOf<Result<SourceRenameResult>>()
        symbols.rename(snapshot, checkNotNull(symbol), "y") { results += it }
        assertEquals(emptyList(), source.renamed, "not on the FX thread")
        settle()

        assertEquals(listOf(Triple(snapshot.text, symbol, "y")), source.renamed, "on the snapshot, not the text now")
        assertEquals(source.renameAnswer, results.single().getOrNull())

        source.failing = true
        symbols.rename(snapshot, symbol, "z") { results += it }
        settle()
        assertTrue(results.last().isFailure)
    }

    @Test
    fun `a rename's result after the editor's symbols closed is dropped`() {
        ask(13)
        settle()
        val (snapshot, symbol) = answers.single()
        val results = mutableListOf<Result<SourceRenameResult>>()
        symbols.rename(snapshot, checkNotNull(symbol), "y") { results += it }
        symbols.close()
        settle()

        assertEquals(emptyList(), results)
    }

    @Test
    fun `a jump records the caret's place and the target's in the history and moves the caret there`() {
        editor.caret = 12
        symbols.moveTo(4)

        assertEquals(listOf(SourcePosition(file, 1, 4) to SourcePosition(file, 0, 4)), records)
        assertEquals(listOf(4), editor.caretMoves)
        assertEquals(SourcePosition(file, 1, 4), symbols.position(12))

        symbols.jump(SourcePosition(file, 1, 4))
        assertEquals(SourcePosition(file, 0, 4) to SourcePosition(file, 1, 4), records.last())
        assertEquals(listOf(4, 12), editor.caretMoves)
    }
}

/**
 * A symbol source over `a: &x 1\nb: *x\n` and texts like it: the anchor `x` at 4 (its definition) and its alias at
 * 12, found at the name's offsets including its end; it records what it was asked and whether it was cancelled then.
 */
internal class FakeSymbolSource : dev.sluide.editors.intelligence.SymbolSource {
    data class Asked(
        val file: Path,
        val text: String,
        val offset: Int,
    )

    val asked = mutableListOf<Asked>()
    val cancelledWhenAnswering = mutableListOf<Boolean>()

    @Volatile
    var failing = false

    /** What [symbolAt] answers, by offset; the anchor and the alias of the text above by default. */
    var answer: (Int) -> SourceSymbol? = { offset ->
        when (offset) {
            in 4..5 -> DEFINITION
            in 12..13 -> ALIAS
            else -> null
        }
    }

    val renamed = mutableListOf<Triple<String, SourceSymbol, String>>()
    var renameAnswer: SourceRenameResult = SourceRenameResult.Refused("refused")

    /** What [nameError] answers. */
    var nameErrorOf: (String) -> String? = { null }

    override fun symbolAt(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): SourceSymbol? {
        asked += Asked(file, text, offset)
        cancelledWhenAnswering += cancelled()
        if (failing) error("secret text")
        return answer(offset)
    }

    override fun nameError(name: String): String? = nameErrorOf(name)

    override fun rename(
        file: Path,
        text: String,
        symbol: SourceSymbol,
        newName: String,
    ): SourceRenameResult {
        renamed += Triple(text, symbol, newName)
        if (failing) error("secret text")
        return renameAnswer
    }

    companion object {
        val DEFINITION = SourceSymbol("x", SourceRange(4, 5), SourceRange(4, 5), listOf(SourceRange(12, 13)), true)
        val ALIAS = SourceSymbol("x", SourceRange(12, 13), SourceRange(4, 5), listOf(SourceRange(12, 13)), true)
    }
}
