package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import dev.sluide.textediting.IndentStyle

// Code viewers of other languages for the core's tests, which cannot use the language viewers of simple-editors. They
// are set up like those (same extensions, highlighters and comment syntax). Python's, Kotlin's, Groovy's and the
// shell's are in the test fixtures.

/** Makefiles, indented with tabs, like simple-editors' MakefileFileViewer. */
internal class MakefileSampleViewer :
    CodeFileViewer(
        setOf("mk"),
        CoreHighlighters.makefile,
        CommentSyntax.HASH,
        names = setOf("makefile", "gnumakefile"),
    ) {
    override val defaultIndent: IndentStyle = IndentStyle.DEFAULT.copy(useTabs = true)
}

/** Caddy's configuration, like simple-editors' CaddyfileFileViewer. */
internal class CaddyfileSampleViewer :
    CodeFileViewer(
        setOf("caddyfile"),
        CoreHighlighters.caddyfile,
        CommentSyntax.HASH,
        names = setOf("caddyfile"),
        namePatterns = listOf(Regex("""caddyfile\..+""")),
    )

/** Ignore files, like simple-editors' IgnoreFileViewer. */
internal class IgnoreSampleViewer :
    CodeFileViewer(
        setOf("gitignore", "dockerignore", "npmignore", "prettierignore", "eslintignore", "helmignore"),
        CoreHighlighters.ignoreFile,
        CommentSyntax.HASH,
    )
