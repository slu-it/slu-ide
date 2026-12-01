package dev.sluide.dockersandbox.ask

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.dockersandbox.AskClaude
import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.settings.FontSettings
import dev.sluide.settings.SettingsStore
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollSettings
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The public [AskClaude] over a real [DockerSandbox] (no terminal started): what `ide` constructs. */
internal class AskClaudeOverSandboxTest {
    @TempDir
    lateinit var root: Path

    private val home by lazy { root.resolve("home").createDirectories() }
    private val project by lazy { home.resolve("project").createDirectories() }
    private val terminals by lazy {
        val store = SettingsStore(root.resolve("settings.properties"))
        Terminals(FontSettings(store, FontSettings.systemDefaults()), TerminalScrollSettings(store))
    }
    private val tasks = BackgroundTasks.forTests()

    @AfterEach
    fun close() {
        terminals.close()
        tasks.close()
    }

    private fun askClaude(sbxInstalled: Boolean) =
        AskClaude(
            DockerSandbox(terminals, home, System.getenv(), CompletableFuture.completedFuture(sbxInstalled)),
            terminals,
            tasks,
            openTab = {},
            selectTab = {},
            showError = {},
            dialogOwner = { null },
        )

    @Test
    fun `is available once sbx is found and asks the sandbox whether a session may start in the folder`() {
        val ask = askClaude(sbxInstalled = true)

        assertTrue(ask.available())
        assertNull(ask.problem(project))
        assertEquals("No folder is open.", ask.problem(null))
        assertNotNull(ask.problem(root.resolve("outside").createDirectories()), "only below the home folder")
        assertNotNull(ask.editorExtension)
    }

    @Test
    fun `is not available without sbx and then names it as the problem`() {
        val ask = askClaude(sbxInstalled = false)

        assertFalse(ask.available())
        assertTrue(ask.problem(project)!!.startsWith("sbx is not installed"), ask.problem(project))
    }
}
