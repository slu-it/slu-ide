package dev.sluide.httpclient

import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.SourceFileViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.isTextFile
import dev.sluide.httpclient.ui.HttpFileView
import dev.sluide.httpclient.ui.HttpSyntaxHighlighter
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/** Shows `.http` and `.rest` files as editable, highlighted requests that can be run ([HttpFileView]). */
@Component
class HttpFileViewer(
    private val highlighters: SyntaxHighlighters,
) : SourceFileViewer {
    override val sourceHighlighter: SyntaxHighlighter = HttpSyntaxHighlighter(highlighters::forLanguage)

    override fun canOpen(file: Path): Boolean = isHttpFile(file) && Files.isReadable(file) && isTextFile(file)

    // `#` comments, as IntelliJ comments out lines of .http files; `//` comments are read too.
    override fun open(file: Path): FileView =
        HttpFileView(file, CodeEditors.open(file, sourceHighlighter, lineComment = "#"), highlighters::forLanguage)
}

private val HTTP_EXTENSIONS = setOf("http", "rest")

/** Whether [file] is a `.http` or `.rest` file by its name, ignoring case: what the HTTP client shows and completes. */
fun isHttpFile(file: Path): Boolean = file.extension.lowercase() in HTTP_EXTENSIONS
