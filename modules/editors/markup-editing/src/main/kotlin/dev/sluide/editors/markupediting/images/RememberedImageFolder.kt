package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.relativePath
import dev.sluide.projectdata.ProjectDataStore
import java.nio.file.InvalidPathException
import java.nio.file.Path

private const val FIELD = "markdownEditing"
private const val IMAGE_FOLDER = "imageFolder"

/**
 * The last folder a pasted image went to in a project, kept in the project's data (ADR 0090, 0206) as
 * `markdownEditing.imageFolder`, relative to the project with `/` (`.` for the project folder itself). The key keeps its
 * Markdown name from before the markup formats shared it: every markup format remembers the one folder per project, so
 * that an image pasted in AsciiDoc goes where the last one pasted in Markdown went (ADR 0211).
 */
internal class RememberedImageFolder(
    private val store: ProjectDataStore,
) {
    /** The remembered folder as an absolute path; null if none, or if the stored value is no text or leaves [project]. */
    fun recall(project: Path): Path? {
        val data = store.read(project) ?: return null
        val stored = data.path(FIELD).path(IMAGE_FOLDER).stringValue(null) ?: return null
        val folder =
            try {
                project.resolve(stored).normalize()
            } catch (_: InvalidPathException) {
                return null
            }
        return folder.takeIf { it.startsWith(project) }
    }

    /** Remembers [folder] for [project]; a folder outside the project is not remembered. */
    fun remember(
        project: Path,
        folder: Path,
    ) {
        if (!folder.startsWith(project)) return
        val relative = relativePath(folder, project)
        store.update(project) { root ->
            val own = root.get(FIELD) as? tools.jackson.databind.node.ObjectNode ?: root.putObject(FIELD)
            own.put(IMAGE_FOLDER, relative)
        }
    }
}
