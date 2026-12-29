package dev.sluide.dockersandbox

import dev.sluide.editors.area.EditorTab
import java.nio.file.Path

private val log = System.getLogger(SessionSetup::class.java.name)

private const val PRIVATE_PREFIX = "SLUIDE_"

/** What the app adds to a Docker Sandbox session ([DockerSandbox.sessionSetup]). */
fun interface SessionSetup {
    /**
     * What to add to the session that [action] is about to start in [folder], or `null` for nothing. Asked only when the
     * session's agent takes arguments ([acceptsAgentArguments]), on the FX thread, before the shell starts.
     */
    fun prepare(
        action: SandboxAction,
        folder: Path,
    ): SessionAddition?
}

/**
 * The additions to one session. [prefix] and [argumentsSuffix] are shell text from the app, put around the command;
 * they must hold no user value and no secret, as the tab's tooltip shows them. Secrets go into [environment], under
 * private `SLUIDE_*` names that the text refers to (other names are ignored). [started] gets the session's tab, before
 * the tab is in the editor area. [ended] is called once, when the session could not be started or its program has
 * ended; it follows the process, not the tab, and may not arrive while the app quits. Both are called on the FX thread.
 */
class SessionAddition(
    val prefix: String,
    val argumentsSuffix: String,
    val environment: Map<String, String>,
    val started: (EditorTab) -> Unit,
    val ended: () -> Unit,
)

/**
 * What [setup] adds to a session of [action] in [folder]; it is not asked when the agent takes no arguments. A setup
 * that fails adds nothing, so that the session still starts.
 */
internal fun sessionAddition(
    setup: SessionSetup?,
    action: SandboxAction,
    folder: Path,
): SessionAddition? {
    if (setup == null || !action.acceptsAgentArguments(folder)) return null
    return try {
        setup.prepare(action, folder)
    } catch (e: Exception) {
        log.log(System.Logger.Level.ERROR, "Preparing the session's additions failed; it starts without them", e)
        null
    }
}

/** The environment of a session: [base] plus the private `SLUIDE_*` variables of [addition]. */
internal fun sessionEnvironment(
    base: Map<String, String>,
    addition: SessionAddition?,
): Map<String, String> {
    val (private, other) =
        addition
            ?.environment
            .orEmpty()
            .entries
            .partition { it.key.startsWith(PRIVATE_PREFIX) }
    if (other.isNotEmpty()) {
        // Names only: the values may be secrets.
        log.log(System.Logger.Level.WARNING, "Ignored environment variables ${other.map { it.key }} of a session")
    }
    return base + private.map { it.toPair() }
}

/** The shell command of a session of [action] with [addition]. */
internal fun sessionCommand(
    action: SandboxAction,
    addition: SessionAddition?,
): String = if (addition == null) action.command else addition.prefix + action.command + addition.argumentsSuffix
