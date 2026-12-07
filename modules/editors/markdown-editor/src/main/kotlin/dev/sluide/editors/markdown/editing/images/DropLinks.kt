package dev.sluide.editors.markdown.editing.images

import dev.sluide.editors.markdown.editing.escapeLabel
import dev.sluide.editors.markdown.editing.linkText
import dev.sluide.editors.markdown.editing.pathDestination
import dev.sluide.editors.markdown.editing.relativePath
import java.nio.file.Path

/**
 * The links for dropped [files] in a document in [markdownFolder] (both absolute and normalized), one per line in the
 * order given: a folder ([isDirectory]) as `[name](path/)` with a trailing slash, an image `![name](path)`, any other
 * file `[name.ext](path)` (all through [linkText]'s path form and escaping).
 */
internal fun dropLinks(
    files: List<Path>,
    markdownFolder: Path,
    isDirectory: (Path) -> Boolean,
): String =
    files.joinToString("\n") { file ->
        if (isDirectory(file)) {
            val name = file.fileName?.toString().orEmpty()
            "[" + escapeLabel(name) + "](" + pathDestination(relativePath(file, markdownFolder) + "/") + ")"
        } else {
            linkText(file, markdownFolder, isImageFile(file))
        }
    }
