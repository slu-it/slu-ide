package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import dev.sluide.textediting.IndentStyle

// Code viewers of other languages for the core's tests, which cannot use the language viewers of file-viewers. They
// are set up like those (same extensions, highlighters and comment syntax). Python's is `PythonSampleViewer` in the
// test fixtures.

/** Kotlin sources, like file-viewers' KotlinFileViewer. */
internal class KotlinSampleViewer : CodeFileViewer(setOf("kt", "kts"), CoreHighlighters.kotlin, CommentSyntax.SLASHES)

/** Makefiles, indented with tabs, like file-viewers' MakefileFileViewer. */
internal class MakefileSampleViewer :
    CodeFileViewer(
        setOf("mk"),
        CoreHighlighters.makefile,
        CommentSyntax.HASH,
        names = setOf("makefile", "gnumakefile"),
    ) {
    override val defaultIndent: IndentStyle = IndentStyle.DEFAULT.copy(useTabs = true)
}

/** Caddy's configuration, like file-viewers' CaddyfileFileViewer. */
internal class CaddyfileSampleViewer :
    CodeFileViewer(
        setOf("caddyfile"),
        CoreHighlighters.caddyfile,
        CommentSyntax.HASH,
        names = setOf("caddyfile"),
        namePatterns = listOf(Regex("""caddyfile\..+""")),
    )

/** Ignore files, like file-viewers' IgnoreFileViewer. */
internal class IgnoreSampleViewer :
    CodeFileViewer(
        setOf("gitignore", "dockerignore", "npmignore", "prettierignore", "eslintignore", "helmignore"),
        CoreHighlighters.ignoreFile,
        CommentSyntax.HASH,
    )

/** The shell's startup files, like file-viewers' ShellFileViewer. */
internal class ShellSampleViewer :
    CodeFileViewer(
        emptySet(),
        CoreHighlighters.shell,
        CommentSyntax.HASH,
        names = setOf(".bashrc", ".bash_profile", ".zshrc", ".zprofile", ".profile"),
    )
