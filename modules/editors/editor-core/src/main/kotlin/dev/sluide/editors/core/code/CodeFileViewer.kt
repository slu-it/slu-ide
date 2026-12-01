package dev.sluide.editors.core.code

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileMatch
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.NameMatch
import dev.sluide.editors.core.ShebangViewer
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import dev.sluide.textediting.IndentStyle
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import java.nio.file.Path

/**
 * Editable, syntax-highlighted view ([CodeView]) of source files with one of the given [extensions], one of the exact
 * file [names] or a whole name matching one of the [namePatterns], all case-insensitive ([canOpen]);
 * [dev.sluide.editors.core.FileViewers] also opens files without an extension with it if no viewer takes them by name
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
    final override val sourceHighlighter: SyntaxHighlighter = highlighter

    /** How lines of this language are commented out. */
    open val comment: CommentSyntax = comment

    private val match = FileMatch(extensions, names, namePatterns, interpreters)

    /** How files are indented that neither `.editorconfig` nor their text decide (ADR 0023). */
    open val defaultIndent: IndentStyle get() = IndentStyle.DEFAULT

    override fun canOpen(file: Path): Boolean = match.matchesName(file)

    /**
     * How the name of [file] matches this viewer, or `null`; [dev.sluide.editors.core.FileViewers] prefers the best
     * match.
     */
    fun nameMatch(file: Path): NameMatch? = match.nameMatch(file)

    override fun opensInterpreter(interpreter: String): Boolean = match.matchesInterpreter(interpreter)

    /**
     * Extends the editor of a view [open] built: called once inside [open], right after the view is built. That is
     * before the tab sets the view's host (`editor.host` is still the no-host default; do not keep it) and before the
     * window's [dev.sluide.editors.core.CodeEditorExtension]s extend the view, so what this adds (toolbar items,
     * layers) comes first and its handle closes before theirs. It also runs for views that never get a host
     * (dialogs) and for confidential content, where the window's extensions do not attach. The returned handle is
     * closed when the view is disposed. If this throws, the view is disposed and the exception is rethrown by [open].
     * Does nothing by default.
     */
    protected open fun extend(editor: ExtensibleCodeEditor): AutoCloseable = AutoCloseable {}

    override fun open(file: Path): FileView {
        val view = CodeView(file, sourceHighlighter, comment, defaultIndent, ownToolbar = true)
        try {
            view.closeOnDispose(extend(view.extensible))
        } catch (e: Throwable) {
            view.dispose()
            throw e
        }
        return view
    }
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
