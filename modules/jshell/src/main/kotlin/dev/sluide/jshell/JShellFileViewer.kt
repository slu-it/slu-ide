package dev.sluide.jshell

import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensionFileViewer
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.isTextFile
import dev.sluide.jshell.view.JShellView
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/**
 * Shows JShell scripts (`.jsh`) as Java source whose snippets run in a live JShell, with the transcript beside it
 * ([JShellView], ADR 0191). It is not a `RunnableFileViewer`: the explorer offers no Run for them.
 */
@Component
class JShellFileViewer :
    SourceFileViewer,
    ExtensionFileViewer {
    override val fileExtensions: Set<String> = setOf("jsh")

    override val sourceHighlighter: SyntaxHighlighter = CoreHighlighters.java

    override fun canOpen(file: Path): Boolean =
        file.extension.lowercase() in fileExtensions && Files.isReadable(file) && isTextFile(file)

    override fun open(file: Path): FileView = JShellView(file, CodeEditors.open(file, sourceHighlighter, "//"))
}
