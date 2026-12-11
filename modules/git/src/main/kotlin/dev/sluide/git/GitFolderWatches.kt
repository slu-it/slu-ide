package dev.sluide.git

import dev.sluide.filewatcher.FileWatcher
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * The watch of the `.git` folder of the repository [GitStatusService] follows: [watch] reports each batch of changes
 * to [onChange] and logs it on [executor], unless [isFollowed] says the repository at its root is no longer the one
 * followed.
 */
internal class GitFolderWatches(
    private val fileWatcher: FileWatcher,
    private val executor: ExecutorService,
    private val isFollowed: (Path) -> Boolean,
    private val onChange: () -> Unit,
) {
    private var gitWatches: List<AutoCloseable> = emptyList()

    fun watch(root: Path) {
        val gitFolder = root.resolve(".git")
        // `refs/` too: dropping a stash other than the only one changes nothing else that is watched, only `refs/stash`
        // (ADR 0107). A .git file (worktrees, submodules) cannot be watched; the handles then do nothing.
        val folders = listOf(gitFolder, gitFolder.resolve("refs"))
        gitWatches =
            folders.map { folder ->
                fileWatcher.watch(folder) { changed ->
                    if (!isFollowed(root)) return@watch
                    logChanges(root, gitFolder, changed)
                    // Reported itself when events were lost or it was deleted: watch both anew if `.git` is there.
                    if (folder in changed && Files.isDirectory(gitFolder)) {
                        close()
                        watch(root)
                    }
                    onChange()
                }
            }
    }

    fun close() {
        gitWatches.forEach(AutoCloseable::close)
        gitWatches = emptyList()
    }

    /** Logs a batch of changes in `.git` on the executor: the listener runs on the JavaFX thread. */
    private fun logChanges(
        root: Path,
        gitFolder: Path,
        changed: List<Path>,
    ) {
        try {
            executor.execute {
                try {
                    val shown = changed.take(MAX_LOGGED_PATHS).joinToString(", ") { relativeToGit(gitFolder, it) }
                    val more =
                        if (changed.size > MAX_LOGGED_PATHS) ", … (+${changed.size - MAX_LOGGED_PATHS} more)" else ""
                    GitStatusLog.info("Changes in .git of $root: $shown$more")
                } catch (_: RuntimeException) {
                    // Logging must not break the status.
                }
            }
        } catch (_: RejectedExecutionException) {
            // Closed.
        }
    }

    private fun relativeToGit(
        gitFolder: Path,
        path: Path,
    ): String =
        if (path.startsWith(gitFolder)) gitFolder.relativize(path).toString().ifEmpty { "." } else path.toString()

    private companion object {
        const val MAX_LOGGED_PATHS = 5
    }
}
