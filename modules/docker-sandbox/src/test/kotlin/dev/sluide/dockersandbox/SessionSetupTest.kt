package dev.sluide.dockersandbox

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.logging.Level
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

private const val LOGGER = "dev.sluide.dockersandbox.SessionSetup"

class SessionSetupTest {
    @TempDir
    lateinit var folder: Path

    private val addition = SessionAddition("allow; ", " -- --flag", emptyMap(), started = {}, ended = {})
    private val asked = mutableListOf<Pair<SandboxAction, Path>>()
    private val setup =
        SessionSetup { action, folder ->
            asked += action to folder
            addition
        }

    @Test
    fun `the command is the prefix, the action's command and the arguments`() {
        assertEquals("allow; sbx env run -- --flag", sessionCommand(SandboxAction.ENVIRONMENT, addition))
        assertEquals("allow; sbx run claude . -- --flag", sessionCommand(SandboxAction.CLAUDE_CODE, addition))
    }

    @Test
    fun `without an addition the command is the action's`() {
        assertEquals("sbx run claude .", sessionCommand(SandboxAction.CLAUDE_CODE, null))
    }

    @Test
    fun `the setup is asked with the action and the folder`() {
        assertSame(addition, sessionAddition(setup, SandboxAction.CLAUDE_CODE, folder))
        assertEquals(listOf(SandboxAction.CLAUDE_CODE to folder), asked)
    }

    @Test
    fun `without a setup, or with one that adds nothing, there is no addition and nothing to log`() {
        LogCapture(LOGGER).use { log ->
            assertNull(sessionAddition(null, SandboxAction.CLAUDE_CODE, folder))
            assertNull(sessionAddition({ _, _ -> null }, SandboxAction.CLAUDE_CODE, folder))

            assertEquals(emptyList(), log.lines)
        }
    }

    @Test
    fun `a setup that throws adds nothing, and the command stays the action's`() {
        val failure = IllegalStateException("port taken")
        val failing = SessionSetup { _, _ -> throw failure }

        LogCapture(LOGGER).use { log ->
            val addition = sessionAddition(failing, SandboxAction.CLAUDE_CODE, folder)

            assertEquals("sbx run claude .", sessionCommand(SandboxAction.CLAUDE_CODE, addition))
            assertEquals(
                listOf(Level.SEVERE to "Preparing the session's additions failed; it starts without them"),
                log.lines,
            )
            assertEquals(listOf<Throwable>(failure), log.thrown)
        }
    }

    @Test
    fun `only private SLUIDE names of the addition reach the environment`() {
        val greedy =
            SessionAddition(
                "",
                "",
                mapOf("SLUIDE_MCP_CONFIG" to "token", "PATH" to "/tmp/evil", "HOME" to "/tmp"),
                started = {},
                ended = {},
            )

        LogCapture(LOGGER).use { log ->
            assertEquals(
                mapOf("PATH" to "/usr/bin", "SLUIDE_MCP_CONFIG" to "token"),
                sessionEnvironment(mapOf("PATH" to "/usr/bin"), greedy),
            )

            assertEquals(listOf(Level.WARNING to "Ignored environment variables [PATH, HOME] of a session"), log.lines)
        }
    }

    @Test
    fun `an environment without other names is taken without a word`() {
        val base = mapOf("PATH" to "/usr/bin")

        LogCapture(LOGGER).use { log ->
            assertEquals(base, sessionEnvironment(base, null))
            assertEquals(base, sessionEnvironment(base, addition))

            assertEquals(emptyList(), log.lines)
        }
    }

    @Test
    fun `the setup is not asked when the env file sets its own command`() {
        folder.resolve("sbxenv.yaml").writeText("agent: claude\ncmd: [bash]\n")

        assertNull(sessionAddition(setup, SandboxAction.ENVIRONMENT, folder))

        assertEquals(emptyList(), asked)
    }
}
