package dev.sluide.dockersandbox

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.io.IOException
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.isReadable
import kotlin.io.path.readBytes
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class AgentArgumentsTest {
    @TempDir
    lateinit var folder: Path

    private val envFile by lazy { folder.resolve("sbxenv.yaml") }

    private fun accepts(yaml: String): Boolean {
        envFile.writeText(yaml)
        return SandboxAction.ENVIRONMENT.acceptsAgentArguments(folder)
    }

    @Test
    fun `Claude Code always accepts them, whatever the folder holds`() {
        assertTrue(SandboxAction.CLAUDE_CODE.acceptsAgentArguments(folder))
        envFile.writeText("agent: codex\ncmd: x\n")
        assertTrue(SandboxAction.CLAUDE_CODE.acceptsAgentArguments(folder))
    }

    @ParameterizedTest
    @MethodSource("accepted")
    fun `an env file that runs Claude Code as it is accepts them`(yaml: String) {
        assertTrue(accepts(yaml))
    }

    @ParameterizedTest
    @MethodSource("refused")
    fun `an env file that does not is refused`(yaml: String) {
        assertFalse(accepts(yaml))
    }

    @Test
    fun `a missing env file is refused`() {
        assertFalse(SandboxAction.ENVIRONMENT.acceptsAgentArguments(folder))
    }

    @Test
    fun `a file that cannot be read is refused`() {
        envFile.writeText("agent: claude\n")
        envFile.setPosixFilePermissions(emptySet())
        // Root reads it anyway.
        assumeFalse(envFile.isReadable())

        assertFalse(SandboxAction.ENVIRONMENT.acceptsAgentArguments(folder))
    }

    @Test
    fun `a folder named sbxenv yaml is refused`() {
        envFile.createDirectories()

        assertFalse(SandboxAction.ENVIRONMENT.acceptsAgentArguments(folder))
    }

    @Test
    fun `a symbolic link is refused, wherever it points`() {
        val outside = folder.resolve("elsewhere").createDirectories().resolve("env.yaml")
        outside.writeText("agent: claude\n")
        envFile.createSymbolicLinkPointingTo(outside)

        assertFalse(SandboxAction.ENVIRONMENT.acceptsAgentArguments(folder))
    }

    @Test
    fun `a named pipe is refused without being opened`() {
        assertEquals(0, ProcessBuilder("mkfifo", envFile.toString()).start().waitFor())
        var opened = false

        val accepted =
            runsPlainClaude(envFile) {
                opened = true
                ByteArray(0)
            }

        assertFalse(accepted)
        assertFalse(opened)
    }

    @Test
    fun `reading the env file does not follow a link put there after the check`() {
        val target = folder.resolve("target.yaml")
        target.writeText("agent: claude\n")
        envFile.createSymbolicLinkPointingTo(target)

        assertFailsWith<IOException> { readEnvFile(envFile) }
    }

    @Test
    fun `a read that blocks, as on a pipe put there after the check, is given up and counts as no`() {
        envFile.writeText("agent: claude\n")
        val pipe = folder.resolve("pipe")
        assertEquals(0, ProcessBuilder("mkfifo", pipe.toString()).start().waitFor())
        val released = CountDownLatch(1)
        val log = LogCapture("dev.sluide.dockersandbox.AgentArguments")
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(10)) {
                val accepted =
                    runsPlainClaude(envFile, 100.milliseconds) {
                        pipe.readBytes().also { released.countDown() }
                    }
                assertFalse(accepted)
            }
            assertEquals(
                listOf(Level.WARNING to "Reading $envFile took over 100ms; the agent gets no arguments"),
                log.lines,
            )
        } finally {
            log.close()
            // A writer that closes at once ends the blocked read.
            ProcessBuilder("sh", "-c", ": > '$pipe'").start().waitFor(5, TimeUnit.SECONDS)
            released.await(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `a file of 1 MiB is read, one byte more is refused`() {
        val head = "agent: claude\n#"
        val limit = 1024 * 1024

        assertTrue(accepts(head + "x".repeat(limit - head.length)))
        assertFalse(accepts(head + "x".repeat(limit - head.length + 1)))
    }

    companion object {
        /** `levels` sequences inside the top-level map; SnakeYAML lets one collection more than its limit through. */
        private fun nested(levels: Int) = "agent: claude\nx: " + "[".repeat(levels) + "]".repeat(levels) + "\n"

        private fun aliases(count: Int) = "agent: claude\na: &a [1]\nx: [" + "*a, ".repeat(count) + "]\n"

        /** Each list holds the one before it nine times. */
        private val bomb =
            "agent: claude\na0: &a0 [x, x, x, x, x, x, x, x, x]\n" +
                (1..9).joinToString("") { "a$it: &a$it [${List(9) { _ -> "*a${it - 1}" }.joinToString()}]\n" }

        @JvmStatic
        fun accepted() =
            listOf(
                "agent: claude",
                "# comment\nagent: \"claude\"\nworkspace: .\n",
                aliases(20),
                nested(20),
            )

        @JvmStatic
        fun refused() =
            listOf(
                "agent: claude\ncmd: [bash]\n",
                "agent: claude\ncmd:\n",
                "agent: claude\nentrypoint: x\n",
                "base: &b {cmd: x}\nagent: claude\n<<: *b\n",
                "agent: codex\n",
                "agent: Claude\n",
                "agent: [claude]\n",
                "workspace: .\n",
                "",
                "- agent: claude\n",
                "claude\n",
                "agent: claude\n  x: [\n",
                "agent: codex\nagent: claude\n",
                "agent: claude\n---\ncmd: x\n",
                "agent: claude\nx: !!java.net.URL [\"http://example.org\"]\n",
                "agent: claude\nx: !own y\n",
                "agent: claude\nx: !!int abc\n",
                bomb,
                aliases(21),
                nested(21),
                nested(100_000),
            )
    }
}
