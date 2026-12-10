package dev.sluide.editors.asciidoc.preview

import java.nio.file.Files
import java.nio.file.Path

/**
 * What [IncludeWatch] watches for the [files] one build included (ADR 0210), found on the build thread, so that the
 * disk checks stay off the FX thread: the [folders] of the files that exist, for a folder that does not the nearest
 * one above it that does, and [awaited], the first missing folder on each such way, whose creation is a change.
 */
internal class IncludeFolders(
    val files: Set<Path>,
    val folders: Set<Path>,
    val awaited: Set<Path>,
) {
    companion object {
        val NONE = IncludeFolders(emptySet(), emptySet(), emptySet())

        /**
         * For [included] (absolute, normalised real paths; a missing file's below an existing folder inside the root, as
         * the engine lists them); [root] is the root's real path.
         */
        fun of(
            included: Set<Path>,
            root: Path,
            isFolder: (Path) -> Boolean = Files::isDirectory,
        ): IncludeFolders {
            val awaited = HashSet<Path>()
            val folders =
                included.mapNotNullTo(LinkedHashSet()) { file ->
                    file.parent?.let { existing(it, root, isFolder, awaited) }
                }
            return IncludeFolders(included, folders, awaited)
        }

        /** [folder] when it exists, else the nearest folder above it that does; the first missing one goes to [missing]. */
        private fun existing(
            folder: Path,
            root: Path,
            isFolder: (Path) -> Boolean,
            missing: MutableSet<Path>,
        ): Path? {
            if (isFolder(folder)) return folder
            var first = folder
            while (true) {
                // Nothing above the root is watched.
                val parent = first.parent?.takeIf { it.startsWith(root) } ?: return null
                if (isFolder(parent)) {
                    missing.add(first)
                    return parent
                }
                first = parent
            }
        }
    }
}

/**
 * Watches the files the last conversion of a preview included and calls [changed] when one of them changes on disk:
 * saved, created or deleted. Each folder of [IncludeFolders] is watched once through [watch] (`FileWatcher.watch`,
 * which reports the changed paths of a folder, or the folder itself when it lost events or is gone). FX thread only,
 * like the `FileWatcher`'s reports.
 */
internal class IncludeWatch(
    private val watch: (Path, (List<Path>) -> Unit) -> AutoCloseable,
    private val changed: () -> Unit,
    private val isFolder: (Path) -> Boolean = Files::isDirectory,
) {
    /** What the last [follow] watches; the listeners that read it exist only after it. */
    private var current = IncludeFolders.NONE

    private val watches = HashMap<Path, AutoCloseable>()

    /** Watches the folders of [included] from now on, and no other. */
    fun follow(included: IncludeFolders) {
        current = included
        val gone = watches.filterKeys { it !in included.folders }
        gone.values.forEach(AutoCloseable::close)
        watches.keys -= gone.keys
        for (folder in included.folders - watches.keys) watches[folder] = watched(folder)
    }

    private fun watched(folder: Path) = watch(folder) { paths -> reported(folder, paths) }

    /** Releases every watch. */
    fun close() = follow(IncludeFolders.NONE)

    private fun reported(
        folder: Path,
        paths: List<Path>,
    ) {
        // The folder itself: it lost events or is gone, so an included file may have changed. The FileWatcher drops a
        // gone folder's key, also when the folder was created again before this report came (a branch switch within
        // its quiet period): a folder that exists is subscribed again, which registers it anew if its key is gone,
        // before the old handle closes, so that a live key is kept throughout. A gone folder is released; the next
        // follow watches it again, or the folder above it.
        if (folder in paths) {
            val old = watches.remove(folder)
            if (isFolder(folder)) watches[folder] = watched(folder)
            old?.close()
        }
        if (paths.any { it in current.files || it in current.awaited || it == folder }) changed()
    }
}
