package dev.sluide.editors.intelligence.workspace

import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.languageservers.DocumentGate
import dev.sluide.languageservers.EnvironmentProblem
import dev.sluide.languageservers.ProblemAction
import dev.sluide.languageservers.ServerState
import dev.sluide.projectdata.ProjectDataStore
import javafx.beans.property.SimpleIntegerProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** When the environment banner shows and what its buttons do (ADR 0151); the view is `CodeIntelligenceUiTest`'s. */
class EnvironmentBannerModelTest {
    @TempDir
    lateinit var data: Path

    private val window = Path.of("/work")
    private val backend = window.resolve("backend")
    private val other = window.resolve("other")
    private val state = SimpleObjectProperty<ServerState>(ServerState.Running)
    private val folder = SimpleObjectProperty<Path?>(backend)
    private val changes = SimpleIntegerProperty()
    private val notNow = FXCollections.observableSet<Path>()
    private val runs = mutableListOf<Triple<Path, String, String>>()
    private val opened = mutableListOf<Path>()
    private var problem: EnvironmentProblem? = null

    private fun prompts() =
        InstallPrompts(ProjectDataStore(data.resolve("p"), data.resolve("shared.json"), emptyList()), Runnable::run)

    private fun problemOf(
        at: Path,
        withAction: Boolean = true,
    ) = EnvironmentProblem(
        at,
        "No virtual environment for ${at.fileName}.",
        if (withAction) {
            listOf(
                ProblemAction.Terminal("Run uv sync", "uv sync (${at.fileName})", "uv sync"),
            )
        } else {
            emptyList()
        },
    )

    private var gate: DocumentGate? = DocumentGate.SERVED

    private fun model(
        prompts: InstallPrompts = prompts(),
        projectFolder: Path? = window,
    ) = EnvironmentBannerModel(
        state,
        folder,
        changes,
        projectFolder,
        "python.environment",
        notNow,
        prompts,
        { problem },
        { gate },
        { opened.add(it) },
    ) { f, n, c -> runs += Triple(f, n, c) }

    @Test
    fun `the notice shows the problem while the server runs`() {
        problem = problemOf(backend)
        assertEquals(problem, model().problem.value)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["Running", "Stopped", "Unavailable"])
    fun `a document that is not served shows its gate's reason whatever the server's state, before the spec's problem`(
        name: String,
    ) {
        problem = problemOf(backend)
        val reason = problemOf(other, withAction = false)
        gate = DocumentGate(false, reason = reason)
        state.value =
            when (name) {
                "Running" -> ServerState.Running
                "Stopped" -> ServerState.Stopped
                else -> ServerState.Unavailable
            }
        val model = model()
        assertEquals(reason, model.problem.value)

        gate = DocumentGate.SERVED
        changes.value++
        assertEquals(if (name == "Running") problem else null, model.problem.value)
    }

    @Test
    fun `a gate that has not answered, or not served without a reason, shows nothing`() {
        problem = problemOf(backend)
        gate = null
        val model = model()
        assertNull(model.problem.value)
        gate = DocumentGate(false)
        changes.value++
        assertNull(model.problem.value, "the spec's problem is for a served document")
    }

    @Test
    fun `Not Now and Don't Ask Again hide the reason of a document that is not served as they hide a problem`() {
        val reason = problemOf(other, withAction = false)
        gate = DocumentGate(false, reason = reason)
        val prompts = prompts()
        val model = model(prompts)
        model.notNow()
        assertNull(model.problem.value)
        assertEquals(setOf(other), notNow.toSet())

        notNow.clear()
        assertEquals(reason, model.problem.value)
        model.dontAskAgain()
        assertNull(model.problem.value)
        assertEquals(setOf("python.environment"), prompts.declined.toSet())
    }

    @Test
    fun `no problem, no notice`() {
        assertNull(model().problem.value)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["Starting", "Stopped", "Failed", "Unavailable", "Untrusted"])
    fun `the notice is hidden while the server does not run, and back when it runs`(name: String) {
        problem = problemOf(backend)
        val model = model()
        state.value =
            when (name) {
                "Starting" -> ServerState.Starting
                "Stopped" -> ServerState.Stopped
                "Failed" -> ServerState.Failed("x")
                "Unavailable" -> ServerState.Unavailable
                else -> ServerState.Untrusted
            }
        assertNull(model.problem.value)

        state.value = ServerState.Running
        assertNotNull(model.problem.value)
    }

    @Test
    fun `the notice vanishes when the problem is gone after the workspace changed`() {
        problem = problemOf(backend)
        val model = model()

        problem = null
        changes.value++

        assertNull(model.problem.value)
    }

    @Test
    fun `Not Now hides the notice of that folder only`() {
        problem = problemOf(backend)
        val model = model()

        model.notNow()
        assertNull(model.problem.value)

        // Another file of another problem folder still shows its notice.
        problem = problemOf(other)
        folder.value = other
        assertEquals(problemOf(other), model.problem.value)
    }

    @Test
    fun `Don't Ask Again hides the notice and is kept under the spec's environment id`() {
        problem = problemOf(backend)
        val prompts = prompts()
        val model = model(prompts)

        model.dontAskAgain()

        assertNull(model.problem.value)
        assertEquals(setOf("python.environment"), prompts.declined.toSet())
        assertEquals(setOf("python.environment"), prompts().declined.toSet())
        assertNull(model(prompts).problem.value)
    }

    @Test
    fun `a problem that is not dismissible shows although its folder is in Not Now`() {
        problem = problemOf(backend)
        val model = model()
        model.notNow()
        assertNull(model.problem.value)

        problem = problemOf(backend).copy(dismissible = false)
        changes.set(changes.get() + 1)

        assertEquals(problem, model.problem.value)
    }

    @Test
    fun `a problem that is not dismissible shows although the spec is declined`() {
        problem = problemOf(backend)
        val prompts = prompts()
        val model = model(prompts)
        model.dontAskAgain()
        assertNull(model.problem.value)

        problem = problemOf(backend).copy(dismissible = false)
        changes.set(changes.get() + 1)

        assertEquals(problem, model.problem.value)
        assertEquals(problem, model(prompts).problem.value)
    }

    @Test
    fun `a dismissible problem stays hidden by Not Now and by a declined spec`() {
        problem = problemOf(backend).copy(dismissible = true)
        val model = model()
        model.notNow()
        assertNull(model.problem.value)

        val declined = model(prompts().also { it.decline("python.environment") })
        assertNull(declined.problem.value)
    }

    @Test
    fun `a terminal action opens its constant command in the problem's folder`() {
        problem = problemOf(backend)
        val model = model()
        model.run(
            model.problem.value!!
                .actions
                .single(),
        )
        assertEquals(listOf(Triple(backend, "uv sync (backend)", "uv sync")), runs)
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `an open-file action opens its file and runs nothing in a terminal`() {
        val log = backend.resolve("log")
        problem = EnvironmentProblem(backend, "Import failed.", listOf(ProblemAction.OpenFile("Show Log", log)))
        val model = model()
        model.run(
            model.problem.value!!
                .actions
                .single(),
        )
        assertEquals(listOf(log), opened)
        assertEquals(emptyList(), runs)
    }

    @Test
    fun `a callback action runs its callback once, and one that throws is contained and the notice stays`() {
        var calls = 0
        problem =
            EnvironmentProblem(
                backend,
                "Import failed.",
                listOf(
                    ProblemAction.Callback("Retry Import") { calls++ },
                    ProblemAction.Callback("Boom") { error("x") },
                ),
            )
        val model = model()
        val (retry, boom) = model.problem.value!!.actions

        model.run(retry)
        model.run(boom)

        assertEquals(1, calls)
        assertEquals(emptyList(), runs)
        assertEquals(
            listOf("Retry Import", "Boom"),
            model.problem.value
                ?.actions
                ?.map { it.label },
        )
    }

    @Test
    fun `a problem without an action has none to run`() {
        problem = problemOf(backend, withAction = false)
        assertEquals(emptyList(), model().problem.value?.actions)
    }

    @Test
    fun `a closed model no longer follows its sources`() {
        problem = problemOf(backend)
        val prompts = prompts()
        val model = model(prompts)

        model.close()
        state.value = ServerState.Stopped
        problem = null
        changes.value++
        notNow.add(backend)
        prompts.decline("python.environment")

        assertEquals(problemOf(backend), model.problem.value)
    }

    @Test
    fun `without a problem the buttons and Not Now do nothing`() {
        val model = model()
        model.run(ProblemAction.Terminal("Run uv sync", "uv sync", "uv sync"))
        model.run(ProblemAction.OpenFile("Show Log", backend.resolve("log")))
        var calls = 0
        model.run(ProblemAction.Callback("Retry") { calls++ })
        model.notNow()

        assertEquals(emptyList(), runs)
        assertEquals(emptyList(), opened)
        assertEquals(0, calls)
        assertEquals(emptySet(), notNow.toSet())
    }

    @Test
    fun `without a project folder there is no notice, not even a gate's reason`() {
        problem = problemOf(backend)
        assertNull(model(projectFolder = null).problem.value)
        gate = DocumentGate(false, reason = problemOf(other, withAction = false))
        assertNull(model(projectFolder = null).problem.value)
    }

    @Test
    fun `a document counts as served unless the model is told otherwise`() {
        problem = problemOf(backend)
        val model =
            EnvironmentBannerModel(
                state = state,
                folder = folder,
                changes = changes,
                projectFolder = window,
                declineId = "python.environment",
                notNow = notNow,
                prompts = prompts(),
                problemOf = { problem },
                openFile = { opened.add(it) },
                runInTerminal = { f, n, c -> runs += Triple(f, n, c) },
            )
        assertEquals(problem, model.problem.value)
    }
}
