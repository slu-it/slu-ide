package dev.sluide.editors.intelligence

import dev.sluide.editors.core.ExtensibleCodeEditor
import java.util.concurrent.CompletableFuture

/**
 * Completion for editors no language server serves (ADR 0145 amendment), shown in the completion popup of the language
 * servers' completion (ADR 0147). Registered with [CodeIntelligence.addCompletionSource].
 */
fun interface CompletionSource {
    /** Typed alone, each asks this source at once, as a server's trigger characters do: a member access by default. */
    val triggerCharacters: List<String> get() = listOf(".")

    /**
     * The completions at [caret] (whole-document offset) of [editor]'s current text, `null` when this source has none
     * for the editor now. Called on the FX thread; the future may complete on any thread; a failed future, or none
     * within the model's timeout (2 s), shows no items.
     */
    fun complete(
        editor: ExtensibleCodeEditor,
        caret: Int,
    ): CompletableFuture<SourceCompletions>?
}

/** The answer of a [CompletionSource]: each item replaces the document from [anchor] to the caret. */
data class SourceCompletions(
    /**
     * A whole-document UTF-16 offset into the text that was asked. It may lie before the word at the caret (the
     * letters, digits and `_` the popup filters by; `-`, `/`, `$`, `.` and `{` end it): then the items filter by their
     * label without the fixed part, the text from the anchor to the word, so a source returns only items whose label
     * starts with that part, ignoring case (`$uu` anchored at `$`: `$uuid`, matched as `uuid`). An anchor on an
     * earlier line counts as the caret line's start for the fixed part.
     */
    val anchor: Int,
    /** In the order the popup shows them while nothing more is typed. */
    val items: List<SourceCompletion>,
)

/**
 * One completion of a [CompletionSource]: [label] shows in the list, [insertText] is inserted, [detail] beside it, and
 * [documentation] (Markdown) in the pane beside the list while it is selected.
 */
data class SourceCompletion(
    val label: String,
    val insertText: String = label,
    val detail: String? = null,
    val documentation: String? = null,
    /**
     * A whole-document UTF-16 offset into the text that was asked, at or after its caret: taking the item replaces from
     * the anchor up to here instead of up to the caret, with Enter and with Tab (an auto-closed `"` behind the caret).
     * The text changed since the question moves it: a change starting before it shifts it by the characters inserted
     * minus those removed, a removal around it puts it at the change's start, and a change starting at or after it
     * (text inserted right at it) leaves it. It never ends before the caret. `null`: up to the caret (Enter) or the
     * word's end (Tab).
     */
    val replaceEnd: Int? = null,
)
