package dev.sluide.shellscripts

import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensionFileViewer
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.RunnableFileViewer
import dev.sluide.editors.core.ShebangViewer
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.interpreterMatches
import dev.sluide.editors.core.isTextFile
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/**
 * Shows shell scripts as source that can be run, with their output beside it ([ShellScriptView], ADR 0089): files
 * with the extensions `.sh`, `.bash`, `.zsh` and `.ksh` ([canOpen]), and text files without an extension whose shebang
 * names `sh`, `bash`, `zsh`, `dash` or `ksh` (picked by [dev.sluide.editors.core.FileViewers] through
 * [opensInterpreter]). Startup files such as `.bashrc` are not scripts to run; the plain shell viewer shows them.
 */
@Component
class ShellScriptFileViewer :
    SourceFileViewer,
    ExtensionFileViewer,
    ShebangViewer,
    RunnableFileViewer {
    override val fileExtensions: Set<String> = setOf("sh", "bash", "zsh", "ksh")

    override val sourceHighlighter: SyntaxHighlighter = CoreHighlighters.shell

    /** Files with one of the [fileExtensions]; scripts without an extension are picked by their shebang instead. */
    override fun canOpen(file: Path): Boolean =
        file.extension.lowercase() in fileExtensions && Files.isReadable(file) && isTextFile(file)

    override fun opensInterpreter(interpreter: String): Boolean = interpreterMatches(interpreter, INTERPRETERS)

    override fun open(file: Path): FileView = ShellScriptView(file, CodeEditors.open(file, sourceHighlighter, "#"))

    private companion object {
        val INTERPRETERS = setOf("sh", "bash", "zsh", "dash", "ksh")
    }
}
