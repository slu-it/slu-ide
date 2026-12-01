package dev.sluide.editors.intelligence.format

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.REFORMAT_KEYS
import javafx.scene.control.MenuItem
import java.util.concurrent.Executor

private val log = System.getLogger(FormatEditor::class.java.name)

/** The note when the text changed while the source worked. */
private const val TEXT_CHANGED = "The text changed. Try again."

/** The note when the editor cannot take the result. */
private const val READ_ONLY = "The file is read-only."

/**
 * The format actions of one editor from a [FormatSource] (ADR 0198): a run takes a snapshot of the editor (text,
 * selection, caret, indent style) and asks the source on [executor]; the answer comes back through [dispatch] and is
 * applied as one edit of the part that differs (one undo step), the caret moved to where the source puts it. What
 * cannot be applied is told through [note] at the caret. FX thread, except the source's work.
 */
internal class FormatEditor(
    private val editor: ExtensibleCodeEditor,
    private val source: FormatSource,
    private val executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    private val note: (offset: Int, text: String) -> Unit,
) : AutoCloseable {
    /** The actions the source offers, in [FormatAction]'s order. */
    val actions: List<FormatAction> = FormatAction.entries.filter { it in source.actions }

    /** Whether the editor has a non-empty selection, which the labels name. */
    val hasSelection: Boolean get() = editor.selection.length > 0

    /** Whether the editor can take the result now: `false` while it is read-only. */
    val canApply: Boolean get() = editor.canApplyEdits

    /** The run out now, at most one. */
    private var running: Run? = null

    /** The version of the editor's text: one more with each change, and with each [fileChanged]. */
    private var version = 0

    private val changes = editor.onTextChange { textChanged() }

    private var closed = false

    /** One run of the source over the text at [version]; [cancelled] is read on the source's thread. */
    private class Run(
        val version: Int,
    ) {
        @Volatile
        var cancelled = false
    }

    /**
     * Runs [action] on the editor's text as it is now; whether the key or menu item that asked was taken: `false` when
     * the source does not offer it. A read-only editor is told so at once, without asking the source.
     */
    fun run(action: FormatAction): Boolean {
        if (action !in actions) return false
        if (!canApply) {
            note(READ_ONLY)
            return true
        }
        if (running != null) return true
        val text = editor.text
        val request =
            FormatRequest(text, editor.selection.takeIf { it.length > 0 }, editor.caretOffset, editor.indentStyle)
        val file = editor.file.value
        val run = Run(version)
        running = run
        executor.execute {
            val outcome =
                runCatching { applicable(text, source.format(file, action, request) { run.cancelled }) }
            dispatch { finished(run, action, outcome) }
        }
        return true
    }

    /** [result] as it is applied to [snapshot]: a change shrunk to the part that differs. */
    private fun applicable(
        snapshot: String,
        result: FormatResult?,
    ): FormatResult? = if (result is FormatResult.Changed) shrink(snapshot, result) else result

    private fun finished(
        run: Run,
        action: FormatAction,
        outcome: Result<FormatResult?>,
    ) {
        if (closed) return
        running = null
        if (run.version != version) {
            note(TEXT_CHANGED)
            return
        }
        val result =
            outcome.getOrElse {
                // Its message may quote the text.
                log.log(System.Logger.Level.WARNING, "The format source failed (${action.verb}): ${it.javaClass.name}")
                note("${action.verb} failed.")
                return
            }
        when (result) {
            is FormatResult.Changed -> {
                apply(result)
            }

            FormatResult.Unchanged -> {
                note(action.unchanged)
            }

            is FormatResult.Refused -> {
                note(result.message)
            }

            null -> {}
        }
    }

    private fun apply(result: FormatResult.Changed) {
        if (!editor.applyEdits(listOf(OffsetEdit(result.start, result.end, result.text)))) {
            note(READ_ONLY)
            return
        }
        editor.moveCaret(result.caret)
    }

    private fun note(text: String) = note(editor.caretOffset, text)

    /** The text is another one now: a result out now no longer fits it, so its run is cancelled. */
    private fun textChanged() {
        version++
        running?.cancelled = true
    }

    /**
     * The editor's file was renamed and the same source stays: a result out now was made for the old name (a source
     * may read it, as JSON's dialect from the extension), so it is dropped as for a changed text.
     */
    fun fileChanged() = textChanged()

    /** The context menu's items, one per action, named for the selection; disabled in a read-only editor. */
    fun menuItems(): List<MenuItem> {
        val editable = canApply
        return actions.map { action ->
            val label = formatLabel(action, hasSelection)
            MenuItem(if (editable) label else "$label (read-only)").apply {
                // Shown only: the key binding takes the key.
                if (action == FormatAction.REFORMAT) accelerator = REFORMAT_KEYS
                if (editable) setOnAction { run(action) } else isDisable = true
            }
        }
    }

    /** Stops for good: the run out is cancelled and its result dropped. */
    override fun close() {
        closed = true
        changes.close()
        running?.cancelled = true
    }
}
