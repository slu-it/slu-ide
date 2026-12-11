package dev.sluide.gitlog.data

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.git.GitCancellation
import dev.sluide.git.GitCommit
import dev.sluide.git.GitComparisonCounts
import dev.sluide.git.GitInProgress
import dev.sluide.git.GitLogFilter
import dev.sluide.git.GitLogPage
import dev.sluide.git.GitRefs
import dev.sluide.git.GitStash
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicLong

/**
 * The reads of [GitLogPages] on the background thread: a page of commits and, for a first page, what goes with it. A
 * result is only handled while [run] is still the run it was started for.
 */
internal class GitLogPageReads(
    private val load: (Path, GitLogFilter, Int, Int, GitCancellation) -> GitLogPage?,
    private val loadRefs: (Path, GitCancellation) -> GitRefs?,
    private val loadHashMatch: (Path, GitLogFilter, GitCancellation) -> GitCommit?,
    private val background: (Runnable) -> Unit,
    private val dispatch: (Runnable) -> Unit,
    private val tasks: BackgroundTasks,
    private val pageSize: Int,
    private val loadPending: (Path, GitCancellation) -> GitInProgress?,
    private val loadRemotes: (Path, GitCancellation) -> List<String>?,
    private val loadStashes: (Path, GitCancellation) -> List<GitStash>?,
    private val loadRemoteLocations: (Path, GitCancellation) -> Map<String, String>?,
    private val loadCounts: (Path, String, GitLogFilter, GitCancellation) -> GitComparisonCounts?,
    private val run: AtomicLong,
) {
    /** A page read from git, and for a first page what is read with it (`null` for further pages). */
    internal class FirstPage(
        val page: GitLogPage?,
        val refs: GitRefs? = null,
        val match: GitCommit? = null,
        val pending: GitInProgress? = null,
        val remotes: List<String>? = null,
        val counts: GitComparisonCounts? = null,
        val stashes: List<GitStash>? = null,
        val remoteLocations: Map<String, String>? = null,
    )

    /**
     * Loads the page after [skip] commits read from git with the [filter]; for the first page then the refs, the
     * cherry-pick or revert in progress, the remotes, the counts of the comparison if there is one, and, if the
     * filter's text could be a hash (not while comparing), the commit it names; and hands them to [handle]. All that
     * is the task [name]. [barFilter] is the filter of the bar, [filter] with the [compared] side's limit.
     */
    fun start(
        root: Path,
        skip: Int,
        name: String,
        filter: GitLogFilter,
        barFilter: GitLogFilter,
        compared: LogComparison?,
        current: Long,
        token: GitCancellation,
        handle: (FirstPage) -> Unit,
    ) {
        background {
            if (run.get() != current || token.cancelled) return@background
            val task = tasks.start(name)
            var thrown: RuntimeException? = null
            val loaded =
                try {
                    loadPage(root, filter, barFilter, compared, skip, current, token)
                } catch (e: RuntimeException) {
                    // A failed page, not a log that stays loading.
                    thrown = e
                    FirstPage(null)
                } catch (t: Throwable) {
                    task.failed(t)
                    throw t
                }
            when {
                thrown != null -> task.failed(thrown)

                // Its git was stopped, or what it read is dropped anyway: no failure.
                token.cancelled -> task.failed(CancellationException("Superseded"))

                loaded.page == null -> task.failed(GitLogState.FAILED.message)

                else -> task.close()
            }
            dispatch {
                if (run.get() == current) handle(loaded)
            }
        }
    }

    /** What [start] reads on the background thread; what goes with a first page only while [current] is the run. */
    private fun loadPage(
        root: Path,
        filter: GitLogFilter,
        barFilter: GitLogFilter,
        compared: LogComparison?,
        skip: Int,
        current: Long,
        token: GitCancellation,
    ): FirstPage {
        val page = load(root, filter, skip, pageSize, token)
        val first = skip == 0 && page != null

        fun <T> read(value: () -> T?): T? = if (first && run.get() == current && !token.cancelled) value() else null
        val refs = read { loadRefs(root, token) }
        val pending = read { loadPending(root, token) }
        val remotes = read { loadRemotes(root, token) }
        val stashes = read { loadStashes(root, token) }
        val locations = read { loadRemoteLocations(root, token) }
        val counts = compared?.let { read { loadCounts(root, it.ref.name, barFilter, token) } }
        val match =
            if (compared == null &&
                HASH_PREFIX.matches(filter.text.trim())
            ) {
                read { loadHashMatch(root, filter, token) }
            } else {
                null
            }
        return FirstPage(page, refs, match, pending, remotes, counts, stashes, locations)
    }

    private companion object {
        /** A text that may name a commit by its hash. */
        val HASH_PREFIX = Regex("[0-9a-fA-F]{4,64}")
    }
}
