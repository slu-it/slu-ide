package dev.sluide.dockersandbox.ask

import java.io.IOException
import java.nio.file.Path

/**
 * [file]: the editor's file or null; [projectFolder]: the window's project folder or null; [text]: the editor's whole
 * text (unsaved edits included); [selectionStart]/[selectionEnd]: offsets into [text], [start, end); equal = no
 * selection (Explain File); [prose]: a text file, not code. Resolves real paths of [file] and [projectFolder], so it
 * touches the file system.
 */
internal fun explainSource(
    file: Path?,
    projectFolder: Path?,
    dirty: Boolean,
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
    prose: Boolean = false,
): ExplainSource {
    val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
    val end = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
    val hasSelection = start < end
    val range = if (hasSelection) lineRange(text, start, end) else null
    val selected = if (hasSelection) text.substring(start, end) else text
    if (file == null) return ExplainSource.Text(selected)
    val relativePath = relativeInProject(file, projectFolder)
    return if (relativePath == null) {
        ExplainSource.OutsideFile(file.fileName?.toString().orEmpty(), range, selected, prose)
    } else {
        ExplainSource.ProjectFile(relativePath, range, if (dirty) selected else null, dirty, prose)
    }
}

/** The path of [file] below [folder] (real paths, joined with `/`), or null when it is not inside or unreadable. */
private fun relativeInProject(
    file: Path,
    folder: Path?,
): String? {
    if (folder == null) return null
    return try {
        val realFile = file.toRealPath()
        val realFolder = folder.toRealPath()
        if (realFile != realFolder && realFile.startsWith(realFolder)) {
            realFolder.relativize(realFile).joinToString("/")
        } else {
            null
        }
    } catch (_: IOException) {
        null
    }
}

/**
 * Lines of the selection [start, end) (non-empty) in [text]; columns only for part of one line. A line break belongs to
 * the line it ends, but a selection that starts on one begins on the next line, and one that ends right after one
 * (column 0 of the next line) stops on the line before.
 */
private fun lineRange(
    text: String,
    start: Int,
    end: Int,
): LineRange {
    if (end - start == 1 && text[start] == '\n') return lineOf(text, start).let { LineRange(it, it) }
    val first = if (text[start] == '\n') start + 1 else start
    val last = if (text[end - 1] == '\n') end - 1 else end
    val firstLine = lineOf(text, first)
    val lastLine = lineOf(text, end - 1)
    if (lastLine != firstLine) return LineRange(firstLine, lastLine)
    val lineStart = text.lastIndexOf('\n', first - 1) + 1
    val newline = text.indexOf('\n', first)
    val lineEnd = if (newline < 0) text.length else newline
    if (first == lineStart && last == lineEnd) return LineRange(firstLine, firstLine)
    return LineRange(firstLine, firstLine, first - lineStart + 1, last - lineStart)
}

private fun lineOf(
    text: String,
    offset: Int,
): Int = 1 + text.take(offset).count { it == '\n' }
