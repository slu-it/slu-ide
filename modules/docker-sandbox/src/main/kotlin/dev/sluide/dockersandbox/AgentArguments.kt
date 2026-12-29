package dev.sluide.dockersandbox

import dev.sluide.backgroundtasks.NamedThreads
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger("dev.sluide.dockersandbox.AgentArguments")

private const val MAX_BYTES = 1024 * 1024
private const val MAX_ALIASES = 20
private const val MAX_NESTING = 20

/**
 * Whether arguments for the agent, after `--`, can be added to this action's command in [folder]. They would replace a
 * command the env file sets, so an [SandboxAction.ENVIRONMENT] session takes them only when its `sbxenv.yaml` names
 * `agent: claude` and neither `cmd` nor `entrypoint`. The file is untrusted: it must be a regular file (no link, which
 * could lead out of the project, and no pipe, which would block) of at most 1 MiB, and anything that cannot be read or
 * parsed within the limits counts as "no". As a sandbox can swap the file between the check and the read, the read
 * follows no link and the caller waits for it at most 1 s.
 */
fun SandboxAction.acceptsAgentArguments(folder: Path): Boolean =
    when (this) {
        SandboxAction.CLAUDE_CODE -> true
        SandboxAction.ENVIRONMENT -> runsPlainClaude(folder.resolve(ENVIRONMENT_FILE))
    }

/** The first bytes of [file], one more than the limit when it is larger. */
internal fun readEnvFile(file: Path): ByteArray =
    Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(MAX_BYTES + 1) }

internal fun runsPlainClaude(
    file: Path,
    timeout: Duration = 1.seconds,
    read: (Path) -> ByteArray = ::readEnvFile,
): Boolean {
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false
    val top =
        try {
            // On a thread of its own: opening a pipe blocks until something writes to it.
            val bytes =
                CompletableFuture
                    .supplyAsync({ read(file) }, { NamedThreads.virtual("sluide-sbxenv-read", it) })
                    .get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            if (bytes.size > MAX_BYTES) return false
            safeYaml().load<Any?>(bytes.inputStream())
        } catch (_: ExecutionException) {
            // The file cannot be read.
            return false
        } catch (_: TimeoutException) {
            log.log(System.Logger.Level.WARNING, "Reading $file took over $timeout; the agent gets no arguments")
            return false
        } catch (_: RuntimeException) {
            // SnakeYAML's own exceptions, and what its constructors throw on values such as `!!int abc`.
            return false
        }
    return top is Map<*, *> && top["agent"] == "claude" && "cmd" !in top.keys && "entrypoint" !in top.keys
}

/** No custom tags, no duplicate keys (the last would win), few aliases and little nesting. */
private fun safeYaml(): Yaml {
    val options =
        LoaderOptions().apply {
            isAllowDuplicateKeys = false
            maxAliasesForCollections = MAX_ALIASES
            nestingDepthLimit = MAX_NESTING
        }
    return Yaml(SafeConstructor(options))
}
