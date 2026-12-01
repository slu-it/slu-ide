package dev.sluide.editors.intelligence.quickfix

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsRunner
import dev.sluide.editors.intelligence.ui.CaretNote
import dev.sluide.editors.intelligence.ui.CaretOverlays
import dev.sluide.editors.intelligence.ui.CaretPopup
import dev.sluide.editors.intelligence.ui.PopupCell
import javafx.scene.control.MenuItem

internal const val STALE_FIXES_MESSAGE = "The text changed. Ask for the quick fixes again."
internal const val PENDING_FIXES_MESSAGE = "The file is still being checked. Try again in a moment."
internal const val FIX_NOT_APPLIED_MESSAGE = "The fix could not be applied."

/**
 * [fixes] as listed: in their order, a fix of the same title and edits offered twice only once; `null` stays `null`.
 */
internal fun listedSourceFixes(fixes: List<SourceFix>?): List<SourceFix>? = fixes?.distinct()

/**
 * What to tell after choosing a fix found at [shownVersion] of the text, `null` if it was applied: the text changed
 * since ([currentVersion] differs, nothing is applied), or [apply] refused the edits.
 */
internal fun chosenSourceFixMessage(
    shownVersion: Int,
    currentVersion: Int,
    apply: () -> Boolean,
): String? =
    when {
        shownVersion != currentVersion -> STALE_FIXES_MESSAGE
        !apply() -> FIX_NOT_APPLIED_MESSAGE
        else -> null
    }

/**
 * The quick fixes of one editor attached to a diagnostics source (ADR 0196): Alt+Enter and "Show Quick Fixes" in the
 * context menu list the fixes of the source's diagnostics at the caret or selection in a popup at the caret, a fix
 * chosen is applied as one undo step. The text changing since they were found, or since the popup opened, refuses
 * them with a message at the caret. The popup items are the [SourceFix]es themselves: `QuickFix` is bound to an lsp4j
 * code action. FX thread.
 */
internal class SourceQuickFixes(
    private val editor: ExtensibleCodeEditor,
    private val runner: SourceDiagnosticsRunner,
) : AutoCloseable {
    private val handles = mutableListOf<AutoCloseable>()
    private var popup: CaretPopup<SourceFix>? = null
    private var notice: CaretNote? = null
    private var shownVersion = -1
    private var closed = false

    // The popup hides when a hover or a note shows (and the note when the popup shows): one overlay per editor.
    private val overlay = CaretOverlays.register(editor, { popup?.isShowing == true }) { popup?.hide() }

    init {
        // Always acts in an attached editor (the popup or the message), so it always takes the key.
        handles += editor.addKeyBinding(QUICK_FIX_KEYS) { show().let { true } }
    }

    /**
     * The context menu item: always shown, the message explains; its accelerator is for show, the binding takes the
     * key.
     */
    fun menuItems(): List<MenuItem> =
        listOf(
            MenuItem("Show Quick Fixes").apply {
                accelerator = QUICK_FIX_KEYS
                setOnAction { show() }
            },
        )

    /** Shows the fixes at the caret or selection, or the message why not. */
    fun show() {
        if (closed) return
        if (!runner.checked) {
            tell(PENDING_FIXES_MESSAGE)
            return
        }
        val selection = editor.selection
        val fixes = listedSourceFixes(runner.fixesAt(selection.start, selection.end))
        if (fixes == null) {
            tell(STALE_FIXES_MESSAGE)
            return
        }
        shownVersion = runner.version
        list(fixes)
    }

    /** What lists [fixes] at the caret (the popup, with a placeholder for none); tests replace it. */
    internal var list: (List<SourceFix>) -> Unit = ::showPopup

    private fun showPopup(fixes: List<SourceFix>) {
        val shown = popup ?: newPopup().also { popup = it }
        overlay.shown()
        shown.placeholder = "No quick fixes"
        shown.setItems(fixes)
        shown.show(editor.caretOffset)
    }

    private fun newPopup() = CaretPopup<SourceFix>(editor, { PopupCell(it.title) }, ::choose, acceptTab = false)

    /** Applies [fix], taken from the popup of the last [show]. */
    internal fun choose(fix: SourceFix) {
        if (closed) return
        chosenSourceFixMessage(shownVersion, runner.version) { applied(fix) }?.let(tell)
    }

    // The edits of a source are unchecked: ones outside the text or overlapping make the editor throw.
    private fun applied(fix: SourceFix): Boolean =
        try {
            editor.applyEdits(fix.edits)
        } catch (_: IllegalArgumentException) {
            false
        }

    /** What shows a message at the caret; tests replace it. */
    internal var tell: (String) -> Unit = ::showNotice

    private fun showNotice(message: String) {
        (notice ?: CaretNote(editor).also { notice = it }).show(editor.caretOffset, message)
    }

    override fun close() {
        closed = true
        handles.forEach { it.close() }
        handles.clear()
        popup?.close()
        notice?.close()
        overlay.close()
    }
}
