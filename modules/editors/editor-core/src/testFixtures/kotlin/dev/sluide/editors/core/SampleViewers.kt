package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax

// Code viewers of languages that other modules' tests compare their own viewers with; those modules cannot use
// simple-editors' viewers. They are set up like them (same extensions, names, highlighters and comment syntax).
// Python's is `PythonSampleViewer`.

/** Kotlin sources, like simple-editors' KotlinFileViewer. */
class KotlinSampleViewer : CodeFileViewer(setOf("kt", "kts"), CoreHighlighters.kotlin, CommentSyntax.SLASHES)

/** Groovy sources and Jenkins pipelines, like simple-editors' GroovyFileViewer. */
class GroovySampleViewer :
    CodeFileViewer(
        setOf("groovy", "gradle"),
        CoreHighlighters.groovy,
        CommentSyntax.SLASHES,
        names = setOf("jenkinsfile"),
        namePatterns = listOf(Regex("""jenkinsfile\..+""")),
    )

/** The shell's startup files, like simple-editors' ShellFileViewer. */
class ShellSampleViewer :
    CodeFileViewer(
        emptySet(),
        CoreHighlighters.shell,
        CommentSyntax.HASH,
        names = setOf(".bashrc", ".bash_profile", ".zshrc", ".zprofile", ".profile"),
    )

/** TOML files and the TOML lock files, like toml-editor's TomlFileViewer. */
class TomlSampleViewer :
    CodeFileViewer(
        setOf("toml"),
        CoreHighlighters.toml,
        CommentSyntax.HASH,
        names = setOf("uv.lock", "poetry.lock", "pdm.lock", "cargo.lock", "pipfile"),
    )
