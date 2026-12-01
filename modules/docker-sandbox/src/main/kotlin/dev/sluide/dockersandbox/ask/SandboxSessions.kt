package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.editors.area.EditorTab
import java.nio.file.Path

/** What Ask Claude uses of the window's [DockerSandbox]; a seam, as `open` starts a real terminal. */
internal interface SandboxSessions {
    /** The running session tabs, oldest first. */
    val running: List<EditorTab>

    /** [DockerSandbox.problem]. */
    fun problem(
        action: SandboxAction,
        folder: Path?,
    ): String?

    /** [DockerSandbox.consoleProblem]: `null` once `sbx` is found. */
    fun consoleProblem(): String?

    /** [DockerSandbox.open]. */
    fun open(
        action: SandboxAction,
        folder: Path?,
    ): EditorTab
}

/** The [SandboxSessions] of a [DockerSandbox]. */
internal class DockerSandboxSessions(
    private val sandbox: DockerSandbox,
) : SandboxSessions {
    override val running: List<EditorTab> get() = sandbox.sessions

    override fun problem(
        action: SandboxAction,
        folder: Path?,
    ) = sandbox.problem(action, folder)

    override fun consoleProblem() = sandbox.consoleProblem()

    override fun open(
        action: SandboxAction,
        folder: Path?,
    ) = sandbox.open(action, folder)
}
