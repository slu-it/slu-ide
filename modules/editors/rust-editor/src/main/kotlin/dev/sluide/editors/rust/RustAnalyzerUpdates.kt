package dev.sluide.editors.rust

import dev.sluide.servertools.GitHubReleases
import dev.sluide.servertools.HttpAnswer
import dev.sluide.servertools.ServerTool
import dev.sluide.servertools.ToolUpdates
import dev.sluide.servertools.gitHubLatestRelease
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.util.concurrent.Executor

/**
 * Checks GitHub for a newer rust-analyzer, only when the user asks (Check for Updates, no background fetch): one `GET`
 * of the latest release from the GitHub API with a 15 s timeout, off the FX thread. A newer version (a date tag) comes
 * with the release of this platform's asset, its size and SHA-256 from GitHub's `digest`.
 */
@Component
class RustAnalyzerUpdates : ToolUpdates {
    private companion object {
        const val REPOSITORY = "rust-lang/rust-analyzer"
    }

    @Autowired
    constructor() : this(RustAnalyzerTool.tool(), { gitHubLatestRelease(REPOSITORY) })

    private constructor(tool: ServerTool, fetch: () -> HttpAnswer) : super(
        tool,
        GitHubReleases(tool.pin, fetch, REPOSITORY, "rust-analyzer"),
    )

    internal constructor(
        tool: ServerTool,
        fetch: () -> HttpAnswer,
        executor: Executor,
        dispatch: (Runnable) -> Unit,
    ) : super(tool, GitHubReleases(tool.pin, fetch, REPOSITORY, "rust-analyzer"), executor, dispatch)
}
