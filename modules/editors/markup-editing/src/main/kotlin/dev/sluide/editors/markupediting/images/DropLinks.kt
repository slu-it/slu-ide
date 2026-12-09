package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.LinkSyntax
import java.nio.file.Path

/**
 * The links for dropped [files] in a document in [documentFolder] (both absolute and normalized), one per line in the
 * order given, as [syntax] writes them: a folder ([isDirectory]) as [LinkSyntax.folderLink], an image (by its
 * extension) as [LinkSyntax.image] with [block], any other file as [LinkSyntax.fileLink].
 */
internal fun dropLinks(
    files: List<Path>,
    documentFolder: Path,
    syntax: LinkSyntax,
    block: Boolean,
    isDirectory: (Path) -> Boolean,
): String =
    files.joinToString("\n") { file ->
        val name = file.fileName?.toString().orEmpty()
        when {
            isDirectory(file) -> syntax.folderLink(name, file, documentFolder)
            isImageFile(file) -> syntax.image(imageName(file), file, documentFolder, block)
            else -> syntax.fileLink(name, file, documentFolder)
        }
    }

/** The label of an image link: [file]'s name without its last extension; a name whose only dot leads keeps it. */
internal fun imageName(file: Path): String {
    val name = file.fileName?.toString().orEmpty()
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) else name
}

/**
 * Whether text put in place of `[start, end)` of [text] has its line to itself: nothing but whitespace before [start]
 * on its line and after [end] on its line.
 */
internal fun onOwnLine(
    text: String,
    start: Int,
    end: Int,
): Boolean {
    val lineStart = text.lastIndexOf('\n', start - 1) + 1
    val lineEnd = text.indexOf('\n', end).let { if (it < 0) text.length else it }
    return text.substring(lineStart, start).isBlank() && text.substring(end, lineEnd).isBlank()
}
