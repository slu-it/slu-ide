package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.rename.RenameView
import dev.sluide.editors.intelligence.rename.caretAfterRename
import dev.sluide.editors.intelligence.rename.wantedName

private val log = System.getLogger(SourceRename::class.java.name)

private const val CANNOT = "Cannot rename this"
private const val CHANGED = "The text changed. Rename again."
private const val READ_ONLY = "The file is read-only."
private const val FAILED = "Rename failed."

/**
 * Rename in one editor with a symbol source (ADR 0201), within its file and without a preview: the symbol at an offset
 * is asked of the source; one it cannot rename notes "Cannot rename this", else the rename field asks for the new name
 * at the symbol's name, refusing what the source's `nameError` names. Enter has the source rename the symbol on the
 * snapshot the field opened for; its edits are applied as one undo step with the caret in the new name, its refusal
 * noted. A text changed meanwhile notes "The text changed. Rename again.", a read-only editor "The file is read-only."
 * FX thread, except the source's work.
 */
internal class SourceRename(
    private val editor: ExtensibleCodeEditor,
    private val symbols: SymbolEditor,
    private val view: RenameView,
) : AutoCloseable {
    /** The question on its way, if any. */
    private var asking: AutoCloseable? = null

    /** Renames the symbol at [offset] (the caret, or a context menu's place). */
    fun start(offset: Int) {
        asking?.close()
        if (!editor.canApplyEdits) return view.note(offset, READ_ONLY)
        asking =
            symbols.ask(offset) { snapshot, symbol ->
                if (symbol == null || !symbol.renamable) view.note(offset, CANNOT) else askName(snapshot, symbol)
            }
    }

    /** Asks for the new name of [symbol], found in [snapshot]. */
    private fun askName(
        snapshot: SymbolSnapshot,
        symbol: SourceSymbol,
    ) {
        val old = symbol.name
        val start = symbol.nameRange.start
        val name = start until symbol.nameRange.end
        val caretInName = (editor.caretOffset - start).coerceIn(0, old.length)
        val check = { typed: String -> typed.trim().takeIf { it != old }?.let(symbols.source::nameError) }
        view.askName(name, old, check) { typed ->
            val wanted = wantedName(old, typed) ?: return@askName
            if (!symbols.current(snapshot)) return@askName view.note(start, CHANGED)
            symbols.rename(snapshot, symbol, wanted) { outcome ->
                if (!symbols.current(snapshot)) return@rename view.note(start, CHANGED)
                outcome.fold({ renamed(start, caretInName, wanted, it) }, { failed(start, it) })
            }
        }
    }

    private fun failed(
        start: Int,
        error: Throwable,
    ) {
        // Its message may quote the text.
        log.log(System.Logger.Level.WARNING, "The symbol source's rename failed: ${error.javaClass.name}")
        view.note(start, FAILED)
    }

    private fun renamed(
        start: Int,
        caretInName: Int,
        name: String,
        result: SourceRenameResult,
    ) {
        when (result) {
            is SourceRenameResult.Refused -> {
                view.note(start, result.message)
            }

            is SourceRenameResult.Edits -> {
                if (!editor.applyEdits(result.edits)) return view.note(start, READ_ONLY)
                editor.moveCaret(caretAfterRename(result.edits, start, caretInName, name.length))
            }
        }
    }

    /** Drops the question on its way and closes the view. */
    override fun close() {
        asking?.close()
        view.close()
    }
}
