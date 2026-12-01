package dev.sluide.editors.intelligence

import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import java.nio.file.Path

/**
 * What a [FormatSource] can do to an editor's text (ADR 0198), in the order the menus list them: [verb] names it in
 * messages ("Reformat failed."), [unchanged] is the note when the text needs no change.
 */
enum class FormatAction(
    val verb: String,
    val unchanged: String,
) {
    REFORMAT("Reformat", "Already formatted"),
    MINIFY("Minify", "Already minified"),
    SORT_KEYS("Sort Keys", "Keys already sorted"),
}

/**
 * A snapshot of the editor a [FormatSource] works on: its [text], the [selection] in it (`null` when nothing is
 * selected), the [caret] and the [indent] style the editor's Tab uses. Offsets are whole-document UTF-16 offsets.
 */
data class FormatRequest(
    val text: String,
    val selection: IndexRange?,
    val caret: Int,
    val indent: IndentStyle,
)

/** What a [FormatSource] answers for a [FormatRequest]. */
sealed interface FormatResult {
    /**
     * Replace [start, end) of the request's text by [text]; [caret] is an offset in the text after the replacement.
     * The editor applies only the part that differs, as one undo step.
     */
    data class Changed(
        val start: Int,
        val end: Int,
        val text: String,
        val caret: Int,
    ) : FormatResult

    /** The text needs no change; the editor notes the action's [FormatAction.unchanged]. */
    data object Unchanged : FormatResult

    /** The action cannot run on this text ("Line 3 has a syntax error."); the editor notes [message]. */
    data class Refused(
        val message: String,
    ) : FormatResult
}

/**
 * Reformat, Minify and Sort Keys for editors no language server serves (ADR 0198), registered with
 * [CodeIntelligence.addFormatSource]: the editor's context menu, Shortcut+Alt+L ([REFORMAT_KEYS]) and the window's
 * [CodeIntelligence.format] run it, at most once at a time per editor.
 */
interface FormatSource {
    /** The actions this source offers; the menus list them in [FormatAction]'s order. */
    val actions: List<FormatAction>

    /** Off the FX thread on a snapshot; returns null once [cancelled] is true. */
    fun format(
        file: Path,
        action: FormatAction,
        request: FormatRequest,
        cancelled: () -> Boolean,
    ): FormatResult?
}
