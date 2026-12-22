package dev.sluide.pythontests

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.pythontests.run.PytestReportParser
import dev.sluide.pythontests.run.RunnerScript
import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestRuns
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.SimpleThreadScope
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The window's beans as Spring builds them, and what they are wired with. */
internal class PythonTestsWiringTest {
    @Test
    fun `Spring builds the window's Python beans from the window's beans alone`() {
        AnnotationConfigApplicationContext().use { context ->
            context.beanFactory.registerScope("window", SimpleThreadScope())
            context.register(
                BackgroundTasks::class.java,
                TestRuns::class.java,
                PythonTests::class.java,
                PythonTestLauncher::class.java,
            )

            assertDoesNotThrow {
                context.refresh()
                context.getBean<PythonTests>()
                context.getBean<PythonTestLauncher>()
            }
        }
    }

    @TempDir
    lateinit var tmp: Path

    @Test
    fun `the window's wiring runs Thoreau's runner and reads its report with the pytest parser`() {
        val project = Files.createDirectories(tmp.toRealPath().resolve("project"))
        val file = Files.writeString(project.resolve("test_a.py"), "def test_x():\n    pass\n")
        val script = RunnerScript(tmp.resolve("cache"))
        val opened = mutableListOf<Pair<Path, Int>>()
        val testRuns = TestRuns(BackgroundTasks.forTests())
        val tests =
            PythonTests(testRuns, script).apply {
                projectFolder = { project }
                lookups = Executor { it.run() }
                dispatch = { it.run() }
            }
        // Set by the window after the beans are built.
        testRuns.openFile = { source, line -> opened += source to line }
        val results = mutableListOf<PythonLaunch>()

        tests.launchFor(file) { results += it }

        val request = assertIs<PythonLaunch.Tests>(results.single()).request
        assertEquals("python3 ${script.file()} test_a.py", request.commandLine)
        val parser = assertIs<PytestReportParser>(request.parser())
        val events =
            parser.report(
                """{"event":"started","id":"test_a.py::test_x","file":"$file","names":["test_x"],"param":null,""" +
                    """"definedIn":"$file","line":0}""",
            )
        assertEquals(TestEvent.SuiteStarted("test_a.py", "test_a.py"), events.first())
        request.navigate!!(TestId("test_a.py", "test_x"))
        assertEquals(listOf(file to 1), opened)
    }
}
