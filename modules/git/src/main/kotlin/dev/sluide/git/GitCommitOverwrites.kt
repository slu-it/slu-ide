package dev.sluide.git

import dev.sluide.git.GitConflictCheck.Companion.GITLINK
import dev.sluide.git.cli.GitCli
import dev.sluide.git.cli.configFlag
import dev.sluide.git.cli.emptyTree
import dev.sluide.git.cli.indexChanges
import dev.sluide.git.cli.indexMatchesHead
import dev.sluide.git.cli.isHeadUnborn
import dev.sluide.git.cli.mergeTree
import dev.sluide.git.cli.otherPaths
import dev.sluide.git.cli.parents
import dev.sluide.git.cli.refusal
import dev.sluide.git.cli.untrackedPaths
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

/**
 * What a hard reset, cherry-pick or revert would overwrite on disk although git does not say so (ADR 0042), for
 * [GitCommits]. [canNameFile] tells whether the JVM can name the working-tree file at a path (ADR 0038).
 */
internal class GitCommitOverwrites(
    private val git: GitCli,
    private val canNameFile: (String) -> Boolean,
) {
    /** See [GitCommits.overwrittenFiles]. */
    fun overwrittenFiles(
        root: Path,
        target: String,
    ): List<String>? {
        if (refusal(target) != null) return null
        val output = git.indexChanges(root, target) ?: return null
        val ignoreCase = git.configFlag(root, "core.ignorecase") ?: return null
        // :<target's mode> <index's mode> <object> <object> <status> NUL <path> NUL
        val records =
            output.split('\u0000').chunked(2).filter { it.size == 2 && it[0].startsWith(':') }.map { (info, path) ->
                val fields = info.removePrefix(":").split(' ')
                Triple(fields.first(), fields.last().firstOrNull(), path)
            }
        val key: (String) -> String = { if (ignoreCase) it.lowercase(Locale.ROOT) else it }
        // Paths only the index has (A), and unmerged ones: tracked, whatever the target says.
        val indexed = records.filter { it.second == 'A' || it.second == 'U' }.mapTo(HashSet()) { key(it.third) }
        val disk = Disk(root) { key(it) in indexed }
        val found = LinkedHashSet<String>()
        for ((mode, status, path) in records) {
            if (status == 'D') found += disk.overwritten(path, submodule = mode == GITLINK) ?: return null
        }
        return found.toList()
    }

    /** See [GitCommits.pickOverwrites]. */
    fun pickOverwrites(
        root: Path,
        kind: GitPick,
        commit: String,
        firstParent: Boolean,
    ): List<String>? {
        if (refusal(commit) != null) return null
        val parents = git.parents(root, commit) ?: return null
        if (parents.size > 1 && !firstParent) return emptyList()
        // Staged changes: git refuses ("your local changes would be overwritten"). Without a HEAD commit there is none.
        if (git.indexMatchesHead(root) == false) return emptyList()
        val emptyTree by lazy { git.emptyTree(root) }
        val parent = parents.firstOrNull() ?: emptyTree ?: return null
        // Onto a branch without commits git picks onto nothing; a HEAD that cannot be read is no answer.
        val unborn = git.isHeadUnborn(root) ?: return null
        val ours = if (unborn) emptyTree ?: return null else "HEAD"
        val tree =
            when (kind) {
                GitPick.CHERRY_PICK -> git.mergeTree(root, base = parent, ours = ours, theirs = commit)
                GitPick.REVERT -> git.mergeTree(root, base = commit, ours = ours, theirs = parent)
            } ?: return null
        val overwritten = overwrittenFiles(root, tree) ?: return null
        if (overwritten.isEmpty()) return overwritten
        val untracked = git.untrackedPaths(root)?.toSet() ?: return null
        return overwritten.filterNot { it in untracked }
    }

    /** What is on disk at a path, as a reset to a commit sees it. */
    private enum class Entry { MISSING, FOLDER, FILE }

    /**
     * The working tree at [root] as the JVM sees it, or git for the paths the JVM cannot name; [tracked] tells the
     * paths in the index.
     */
    private inner class Disk(
        private val root: Path,
        private val tracked: (String) -> Boolean,
    ) {
        /** Every file not in the index, read once if needed; `null` if git failed. */
        private val others by lazy { git.otherPaths(root)?.toSet() }

        /**
         * What a checkout of the file or [submodule] at [path] overwrites or deletes that is not tracked; `null` if that
         * cannot be read.
         */
        fun overwritten(
            path: String,
            submodule: Boolean,
        ): List<String>? {
            val folders = path.split('/').dropLast(1).runningReduce { folder, name -> "$folder/$name" }
            for (folder in folders) {
                // A tracked file in place of the folder: a local change at most, and nothing can be below it.
                if (tracked(folder)) return emptyList()
                when (entry(folder) ?: return null) {
                    Entry.MISSING -> {
                        return emptyList()
                    }

                    Entry.FILE -> {
                        return listOf(folder)
                    }

                    Entry.FOLDER -> {}
                }
            }
            if (tracked(path)) return emptyList()
            return when (entry(path) ?: return null) {
                Entry.MISSING -> emptyList()
                Entry.FILE -> listOf(path)
                Entry.FOLDER -> if (submodule) emptyList() else untrackedBelow(path)
            }
        }

        /** What is at [path], not following a link (a link is a file); `null` if that cannot be read. */
        private fun entry(path: String): Entry? {
            val file = localFile(root, path, canNameFile)
            if (file == null) {
                val listed = others ?: return null
                return when {
                    path in listed -> Entry.FILE
                    listed.any { it.startsWith("$path/") } -> Entry.FOLDER
                    else -> Entry.MISSING
                }
            }
            return when {
                Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS) -> Entry.FOLDER
                Files.exists(file, LinkOption.NOFOLLOW_LINKS) -> Entry.FILE
                else -> Entry.MISSING
            }
        }

        /**
         * The files and links below the folder [path] that are not tracked, a nested repository (a folder with `.git`)
         * once as its folder with a trailing `/`, as git lists it; `null` if that cannot be read.
         */
        private fun untrackedBelow(path: String): List<String>? {
            val folder =
                localFile(root, path, canNameFile) ?: return others?.filter { it.startsWith("$path/") && !tracked(it) }
            val found = mutableListOf<String>()

            fun relative(file: Path) =
                (
                    listOf(
                        path,
                    ) + folder.relativize(file).map(Path::toString)
                ).filter(String::isNotEmpty).joinToString("/")
            return try {
                Files.walkFileTree(
                    folder,
                    object : SimpleFileVisitor<Path>() {
                        override fun preVisitDirectory(
                            dir: Path,
                            attributes: BasicFileAttributes,
                        ): FileVisitResult {
                            val repository = Files.exists(dir.resolve(".git"), LinkOption.NOFOLLOW_LINKS)
                            if (!repository) return FileVisitResult.CONTINUE
                            // Its history goes with it: one entry, not its objects.
                            found += relative(dir) + "/"
                            return FileVisitResult.SKIP_SUBTREE
                        }

                        override fun visitFile(
                            file: Path,
                            attributes: BasicFileAttributes,
                        ): FileVisitResult {
                            relative(file).takeIf { !tracked(it) }?.let(found::add)
                            return FileVisitResult.CONTINUE
                        }
                    },
                )
                found.sorted()
            } catch (_: IOException) {
                null
            }
        }
    }
}
