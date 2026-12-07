package dev.sluide.editors.markdown.editing.links

import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.markdown.editing.decodedLinkPath
import dev.sluide.editors.markdown.editing.escapedPath
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** At most this many entries of a folder are offered. */
internal const val MAX_PATH_ITEMS = 500

/**
 * The completion of the typed path in [context]: the entries of its folder (relative to [markdownFolder]; a leading
 * `/` is [projectRoot]), folders first with a trailing `/`, then files, each by name ignoring case, up to
 * [MAX_PATH_ITEMS]. Hidden entries (a leading dot) and names with a line break are left out. The labels start with the
 * fixed part of the typed name (the part before its last word), as the completion popup requires. A name with
 * whitespace or parentheses is offered only in a destination that starts with `<` ([LinkContext.bracketed]); the
 * inserted text is escaped as [escapedPath] has it (angle brackets and backslashes are escapes, safe anywhere); there is no folder, a failing listing or none: no items.
 * Reads names only; call it off the FX thread.
 */
internal fun pathCompletions(
    context: LinkContext,
    markdownFolder: Path,
    projectRoot: Path,
): List<SourceCompletion> {
    // Split at the typed slashes, not at a decoded %2F: that one belongs to the name being typed.
    val slash = context.path.lastIndexOf('/') + 1
    val folderPart = decodePath(context.path.substring(0, slash))
    val fixed = decodePath(context.path.substring(slash)).dropLastWhile { it.isLetterOrDigit() || it == '_' }
    val folder =
        try {
            val resolved =
                if (folderPart.startsWith("/")) {
                    projectRoot.resolve(folderPart.trimStart('/'))
                } else {
                    markdownFolder.resolve(folderPart)
                }
            resolved.normalize()
        } catch (_: InvalidPathException) {
            return emptyList()
        }
    val entries =
        try {
            Files.newDirectoryStream(folder).use { stream ->
                stream.map { it.fileName.toString() to Files.isDirectory(it) }
            }
        } catch (_: IOException) {
            return emptyList()
        }
    return entries
        .filter { (name, _) -> !name.startsWith(".") && name.none { it == '\n' || it == '\r' } }
        .filter { (name, _) -> name.startsWith(fixed, ignoreCase = true) }
        .filter { (name, _) -> context.bracketed || name.none { it.isWhitespace() || it in "()" } }
        .sortedWith(compareBy<Pair<String, Boolean>>({ !it.second }, { it.first.lowercase() }, { it.first }))
        .take(MAX_PATH_ITEMS)
        .map { (name, directory) ->
            val suffix = if (directory) "/" else ""
            SourceCompletion(
                label = name + suffix,
                insertText = escapedPath(name) + suffix,
                detail = if (directory) "Folder" else null,
            )
        }
}

/** The typed path with its escapes undone as the preview does ([decodedLinkPath]); as typed while it is no escape yet. */
internal fun decodePath(path: String): String = decodedLinkPath(path) ?: path
