package dev.sluide.fileviewers.code

import dev.sluide.fileviewers.FileMatch
import dev.sluide.fileviewers.FileView
import dev.sluide.fileviewers.NameMatch
import dev.sluide.fileviewers.ShebangViewer
import dev.sluide.fileviewers.SourceFileViewer
import dev.sluide.fileviewers.SyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import dev.sluide.textediting.IndentStyle
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import java.nio.file.Path

/**
 * Editable, syntax-highlighted view ([CodeView]) of source files with one of the given [extensions], one of the exact
 * file [names] or a whole name matching one of the [namePatterns], all case-insensitive ([canOpen]);
 * [dev.sluide.fileviewers.FileViewers] also opens files without an extension with it if no viewer takes them by name
 * and their shebang names one of the [interpreters] (`#!/usr/bin/env python3`; [FileMatch], [ShebangViewer]).
 * Subclasses pick the language via [sourceHighlighter] and how it comments out lines via [comment]; see `PythonFileViewer`.
 */
abstract class CodeFileViewer protected constructor(
    extensions: Set<String>,
    highlighter: SyntaxHighlighter,
    comment: CommentSyntax = CommentSyntax.NONE,
    names: Set<String> = emptySet(),
    namePatterns: List<Regex> = emptyList(),
    interpreters: Set<String> = emptySet(),
) : ShebangViewer,
    SourceFileViewer {
    override val sourceHighlighter: SyntaxHighlighter = highlighter

    /** How lines of this language are commented out. */
    open val comment: CommentSyntax = comment

    private val match = FileMatch(extensions, names, namePatterns, interpreters)

    /** How files are indented that neither `.editorconfig` nor their text decide (ADR 0023). */
    open val defaultIndent: IndentStyle get() = IndentStyle.DEFAULT

    override fun canOpen(file: Path): Boolean = match.matchesName(file)

    /**
     * How the name of [file] matches this viewer, or `null`; [dev.sluide.fileviewers.FileViewers] prefers the best
     * match.
     */
    fun nameMatch(file: Path): NameMatch? = match.nameMatch(file)

    override fun opensInterpreter(interpreter: String): Boolean = match.matchesInterpreter(interpreter)

    override fun open(file: Path): FileView =
        CodeView(file, sourceHighlighter, comment, defaultIndent, ownToolbar = true)
}

/** The token style classes of [text] found by [highlighter], for a RichTextFX area. */
internal fun codeStyleSpans(
    text: String,
    highlighter: SyntaxHighlighter,
): StyleSpans<Collection<String>> {
    val builder = StyleSpansBuilder<Collection<String>>()
    var position = 0
    for (span in highlighter.highlight(text)) {
        builder.add(emptyList(), span.start - position)
        builder.add(listOf(span.style.styleClass), span.end - span.start)
        position = span.end
    }
    builder.add(emptyList(), text.length - position)
    return builder.create()
}
