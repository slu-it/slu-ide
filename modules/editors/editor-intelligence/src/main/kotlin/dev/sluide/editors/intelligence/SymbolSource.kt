package dev.sluide.editors.intelligence

import dev.sluide.editors.core.OffsetEdit
import java.nio.file.Path

/** A range `[start, end)` of whole-document UTF-16 offsets into the text a [SymbolSource] was given. */
data class SourceRange(
    val start: Int,
    val end: Int,
)

/**
 * The symbol a [SymbolSource] found at an offset (ADR 0201): its [name] at [nameRange] (the name only, without a sigil
 * such as YAML's `&` or `*`), the [definition]'s name (`null`: none known; equal to [nameRange] on the definition
 * itself), its [usages] (the references, the definition not among them) and whether it can be [renamable]. All ranges
 * are of the same text.
 */
data class SourceSymbol(
    val name: String,
    val nameRange: SourceRange,
    val definition: SourceRange?,
    val usages: List<SourceRange>,
    val renamable: Boolean,
)

/** What a [SymbolSource] answers to a rename: the [Edits] of the text, or why it [Refused]. */
sealed interface SourceRenameResult {
    /** The edits of the text the rename was asked on, applied as one undo step; offsets as [SourceRange]'s. */
    data class Edits(
        val edits: List<OffsetEdit>,
    ) : SourceRenameResult

    /** Nothing changes; [message] is shown at the caret. */
    data class Refused(
        val message: String,
    ) : SourceRenameResult
}

/**
 * The symbols of the editors whose file no language server serves (ADR 0201): go to definition, find usages, the
 * occurrences at the caret and rename, all within the file. Registered with [CodeIntelligence.addSymbolSource].
 */
interface SymbolSource {
    /**
     * The symbol at [offset] in [text] (the caret, or where Shortcut was clicked; a name the offset touches at its
     * start or end counts), `null` for none. Off the FX thread on a snapshot of the editor's text; returns early (any
     * result) once [cancelled] is true: the text changed, the editor closed.
     */
    fun symbolAt(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): SourceSymbol?

    /** What is wrong with [name] as a new name for a symbol (an error text), `null` if nothing is. FX thread, cheap. */
    fun nameError(name: String): String?

    /** Renames [symbol] to [newName] in [text], the same snapshot [symbolAt] found it in. Off the FX thread. */
    fun rename(
        file: Path,
        text: String,
        symbol: SourceSymbol,
        newName: String,
    ): SourceRenameResult
}
