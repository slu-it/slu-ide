package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.SymbolSource
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.textediting.TextPosition
import java.nio.file.Path
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

private val log = System.getLogger(SymbolEditor::class.java.name)

/** The editor's text as a [SymbolEditor] asked its source about it: [file], [text] and its [version]. */
internal class SymbolSnapshot(
    val file: Path,
    val text: String,
    val version: Int,
)

/**
 * The symbols of one editor from a [SymbolSource] (ADR 0201): each question takes a snapshot of the editor (file, text,
 * version) on the FX thread and asks the source on [executor]; the answer comes back through [dispatch] and is dropped
 * when the text changed meanwhile (the question is cancelled then, as by its handle). A jump to a place [record]s it in
 * the window's Back/Forward history and moves the caret as navigation does, scrolling only as needed. FX thread,
 * except the source's work.
 */
internal class SymbolEditor(
    private val editor: ExtensibleCodeEditor,
    /** The source asked. */
    val source: SymbolSource,
    private val executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    private val record: (from: SourcePosition, to: SourcePosition) -> Unit,
) : AutoCloseable {
    /** The version of the editor's text: one more with each change and each [fileChanged]; read off the FX thread too. */
    @Volatile
    var version = 0
        private set

    @Volatile
    private var closed = false

    private val changes = editor.onTextChange { textChanged() }

    /**
     * Asks the source for the symbol at [offset] of the text as it is now; [done] gets the snapshot and the answer on
     * the FX thread unless the text changed, this closed or the handle was closed first. A source that fails answers
     * `null`.
     */
    fun ask(
        offset: Int,
        done: (SymbolSnapshot, SourceSymbol?) -> Unit,
    ): AutoCloseable {
        val snapshot = snapshot()
        // Read on the source's thread too.
        val dropped = AtomicBoolean()
        val cancelled = { dropped.get() || closed || version != snapshot.version }
        executor.execute {
            val symbol =
                runCatching { source.symbolAt(snapshot.file, snapshot.text, offset, cancelled) }
                    .getOrElse {
                        // Its message may quote the text.
                        log.log(System.Logger.Level.WARNING, "The symbol source failed: ${it.javaClass.name}")
                        null
                    }
            dispatch { if (!cancelled()) done(snapshot, symbol) }
        }
        return AutoCloseable { dropped.set(true) }
    }

    /**
     * Asks the source to rename [symbol] of [snapshot] to [newName]; [done] gets its result, or the source's failure,
     * on the FX thread unless this closed first.
     */
    fun rename(
        snapshot: SymbolSnapshot,
        symbol: SourceSymbol,
        newName: String,
        done: (Result<SourceRenameResult>) -> Unit,
    ) {
        executor.execute {
            val result = runCatching { source.rename(snapshot.file, snapshot.text, symbol, newName) }
            dispatch { if (!closed) done(result) }
        }
    }

    /** Whether the editor's text is still the one of [snapshot]. */
    fun current(snapshot: SymbolSnapshot): Boolean = snapshot.version == version

    /** The place of [offset] in the editor's file. */
    fun position(offset: Int): SourcePosition {
        val position = editor.positionOf(offset)
        return SourcePosition(editor.file.value, position.line, position.column)
    }

    /** Jumps to [offset] of the text as it is now: recorded in the history, the caret moved there. */
    fun moveTo(offset: Int) {
        record(position(editor.caretOffset), position(offset))
        editor.jumpTo(offset)
    }

    /** Jumps to [position] in the editor's file, as [moveTo]. */
    fun jump(position: SourcePosition) = moveTo(editor.offsetOf(TextPosition(position.line, position.column)))

    /** The editor's file was renamed and the same source stays: what is on its way was asked for the old name. */
    fun fileChanged() = textChanged()

    private fun snapshot() = SymbolSnapshot(editor.file.value, editor.text, version)

    private fun textChanged() {
        version++
    }

    /** Stops for good: what is on its way is cancelled and dropped. */
    override fun close() {
        closed = true
        changes.close()
    }
}
