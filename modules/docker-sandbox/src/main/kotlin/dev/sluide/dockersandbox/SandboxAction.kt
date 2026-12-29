package dev.sluide.dockersandbox

import java.nio.file.Path
import kotlin.io.path.isRegularFile

/**
 * What can be started in a Docker sandbox: the menu and error [title] and the `sbx` [command] run in the project
 * folder. Every session's tab is named [TAB_NAME] plus a number, whatever the action.
 */
enum class SandboxAction(
    val title: String,
    internal val command: String,
    /** A file the project folder must contain, or `null`. */
    internal val requiredFile: String?,
) {
    CLAUDE_CODE("Claude Code", "sbx run claude .", null),
    ENVIRONMENT("Environment", "sbx env run", ENVIRONMENT_FILE),
    ;

    companion object {
        /** The name of every session tab, followed by the window's session number: "Docker Sandbox 1". */
        const val TAB_NAME = "Docker Sandbox"

        /** The action the menu offers for [folder]: [ENVIRONMENT] if it has a regular `sbxenv.yaml`, else [CLAUDE_CODE]. */
        fun forFolder(folder: Path?): SandboxAction =
            if (folder != null && folder.resolve(ENVIRONMENT_FILE).isRegularFile()) ENVIRONMENT else CLAUDE_CODE
    }
}

internal const val ENVIRONMENT_FILE = "sbxenv.yaml"
