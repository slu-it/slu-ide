package dev.sluide.git

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.git.cli.GitCli
import dev.sluide.git.cli.diffToHead
import dev.sluide.git.cli.headContent
import dev.sluide.git.cli.ignoreRules
import dev.sluide.git.cli.unignoredFolders
import dev.sluide.git.parse.GitDiffParser
import dev.sluide.textediting.decodeTextLeniently
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * The requests of [GitStatusService] that run git for one file or folder list on a thread of their own, apart from the
 * status cycles (ADR 0062): the diffs against `HEAD`, the ignore rules and the folders with unignored files. [followed]
 * is the repository the service follows, [allowsGit] whether git may run for it, [dispatch] where the answers go.
 */
internal class GitStatusQueries(
    private val git: GitCli,
    private val dispatch: (Runnable) -> Unit,
    private val followed: () -> GitStatusTarget?,
    private val allowsGit: (GitStatusTarget?) -> Boolean,
) {
    /** Runs the diffs of [diffAsync], so that they never wait behind a slow status run or trust check (ADR 0062). */
    private val diffExecutor = NamedThreads.single("sluide-git-diff")

    /** The newest request of [diffAsync] by file, which alone is answered. */
    private val diffs = NewestRequests<Path>(diffExecutor, dispatch)

    /** The newest request of [ignoreRulesAsync] by file, apart from the diffs. */
    private val ignoreRulesRequests = NewestRequests<Path>(diffExecutor, dispatch)

    /** The newest request of [unignoredFoldersAsync] by its folders. */
    private val unignored = NewestRequests<List<Path>>(diffExecutor, dispatch)

    /** See [GitStatusService.diffAsync]. */
    fun diffAsync(
        file: Path,
        done: (GitDiff?) -> Unit,
    ) {
        val path = file.toAbsolutePath().normalize()
        val current = followed()
        // Not for a repository no longer followed: GitStatusService.open emptied the snapshot, which asks anew.
        diffs.submit(path, { followed() === current }, { diff(current, path, it) }, done)
    }

    /** Drops the request for the diff of [file], if any, e.g. once it has no diff anyway; its git is stopped. */
    fun cancelDiff(file: Path) {
        diffs.cancel(file.toAbsolutePath().normalize())
    }

    /** See [GitStatusService.ignoreRulesAsync]. */
    fun ignoreRulesAsync(
        file: Path,
        done: (GitIgnoreRules?) -> Unit,
    ) {
        val path = file.toAbsolutePath().normalize()
        val current = followed()
        ignoreRulesRequests.submit(
            path,
            { followed() === current },
            { request -> current?.takeIf(allowsGit)?.let { git.ignoreRules(it.root, path, request) } },
            done,
        )
    }

    /** Drops the request of [ignoreRulesAsync] for [file], if any; its git is stopped. */
    fun cancelIgnoreRules(file: Path) {
        ignoreRulesRequests.cancel(file.toAbsolutePath().normalize())
    }

    /** See [GitStatusService.unignoredFoldersAsync]. */
    fun unignoredFoldersAsync(
        folders: List<Path>,
        done: (List<Path>?) -> Unit,
    ) {
        val current = followed()
        unignored.submit(
            folders,
            { followed() === current },
            { request -> current?.takeIf(allowsGit)?.let { git.unignoredFolders(it.root, folders, request) } },
            done,
        )
    }

    /** The diff of [diffAsync], on its thread: git runs only while [current] is followed and allowed to run. */
    private fun diff(
        current: GitStatusTarget?,
        path: Path,
        cancellation: GitCancellation,
    ): GitDiff? {
        if (current == null || !allowsGit(current)) return null
        // Decoded as the editor decodes the file: UTF-8 or Windows-1252 (ADR 0098).
        val original = git.headContent(current.root, path, cancellation)?.let(::decodeTextLeniently) ?: return null
        val output = git.diffToHead(current.root, path, cancellation) ?: return null
        return GitDiff(original, GitDiffParser.parse(output))
    }

    fun close() {
        diffExecutor.shutdownNow()
    }

    fun awaitClosed(millis: Long): Boolean = diffExecutor.awaitTermination(millis, TimeUnit.MILLISECONDS)
}
