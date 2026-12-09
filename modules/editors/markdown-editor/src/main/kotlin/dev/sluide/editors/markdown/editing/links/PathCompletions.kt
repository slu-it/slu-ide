package dev.sluide.editors.markdown.editing.links

import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.markdown.editing.decodedLinkPath
import dev.sluide.editors.markdown.editing.escapedPath
import dev.sluide.editors.markupediting.listFolder
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * The completion of the typed path in [context]: the entries of its folder (relative to [markdownFolder]; a leading
 * `/` is [projectRoot]), folders first with a trailing `/`, then files, as [listFolder] lists them (sorted,
 * capped, hidden entries and names with a line break left out). The labels start with the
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
    return listFolder(folder, fixed) { name ->
        context.bracketed || name.none { it.isWhitespace() || it in "()" }
    }.map { (name, directory) ->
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
