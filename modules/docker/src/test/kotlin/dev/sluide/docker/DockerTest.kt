package dev.sluide.docker

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.docker.cli.FakeDockerCli
import dev.sluide.docker.run.DockerRunStore
import dev.sluide.docker.run.RunOptions
import dev.sluide.docker.tab.FAKE_ENVIRONMENT
import dev.sluide.docker.tab.awaitTrue
import dev.sluide.docker.tab.fakeSession
import dev.sluide.docker.tab.network
import dev.sluide.docker.tab.volume
import dev.sluide.editors.area.EditorTab
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.terminal.TerminalStartException
import javafx.beans.property.SimpleStringProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Shell action of [Docker], which round 2's Compose view uses too, with a fake terminal opener. */
class DockerTest {
    private class FakeTab(
        name: String,
    ) : EditorTab {
        override val title: ObservableValue<String> = SimpleStringProperty(name)
        override val tooltip = name
        override val content: Node get() = error("not shown")
    }

    @TempDir
    lateinit var dir: Path

    private val cli = FakeDockerCli()
    private val session = fakeSession(cli)
    private val data by lazy { ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList()) }
    private val questions = mutableListOf<Triple<RunOptions, List<String>, List<String>>>()
    private var answer: (RunOptions) -> RunOptions? = { it }
    private val started = mutableListOf<List<Any>>()
    private val opened = mutableListOf<String>()
    private var failure: TerminalStartException? = null
    private var tabsShown = 0
    private val home = Path.of("/home/me")
    private val docker by lazy {
        Docker(session, BackgroundTasks.forTests(), { folder, name, command, environment ->
            failure?.let { throw it }
            started += listOf(folder, name, command, environment)
            FakeTab(name)
        }, home, DockerRunStore(data), fx = { it.run() }, askRun = { _, initial, networks, volumes ->
            questions += Triple(initial, networks, volumes)
            answer(initial)
        }).apply {
            openTab = { opened += it.title.value }
            showTab = { tabsShown++ }
        }
    }

    @AfterTest
    fun close() = session.close()

    @Test
    fun `Shell opens a terminal tab running docker exec with the CLI's environment, in the project or home folder`() {
        session.refresh()

        docker.openShell("abc", "web-1")
        docker.projectFolder.set(Path.of("/work/shop"))
        docker.openShell("abc", "web-1")

        val command = "'/usr/bin/docker' exec -it 'abc' sh -c 'command -v bash >/dev/null 2>&1 && exec bash || exec sh'"
        assertEquals(
            listOf(
                listOf(home, "web-1 (shell)", command, FAKE_ENVIRONMENT),
                listOf(Path.of("/work/shop"), "web-1 (shell)", command, FAKE_ENVIRONMENT),
            ),
            started,
        )
        assertEquals(listOf("web-1 (shell)", "web-1 (shell)"), opened)
        assertEquals(0, tabsShown)
    }

    @Test
    fun `a shell that cannot start, or no Docker, opens no tab and shows the Docker tab with the error`() {
        docker.openShell("abc", "web-1")
        session.refresh()
        failure = TerminalStartException("zsh could not be started", IOException("gone"))
        docker.openShell("abc", "web-1")

        assertEquals(emptyList(), opened)
        assertEquals(2, tabsShown)
    }

    @Test
    fun `runImage asks with the session's networks and volumes, runs detached through the session`() {
        cli.networks = listOf(network("bridge"), network("shop"))
        cli.volumes = listOf(volume("data", inUse = false))
        session.refresh()
        answer = { it.copy(name = "web") }

        docker.runImage("nginx:1")

        assertEquals(Triple(RunOptions("nginx:1"), listOf("bridge", "shop"), listOf("data")), questions.single())
        // The run happens on the session's own thread; that it ends in the Docker tab is DockerTabUiTest's check.
        awaitTrue("the run") { cli.runCalls.isNotEmpty() }
        assertEquals(listOf(listOf("run", "-d", "--name", "web", "nginx:1")), cli.runCalls.toList())
    }
}
