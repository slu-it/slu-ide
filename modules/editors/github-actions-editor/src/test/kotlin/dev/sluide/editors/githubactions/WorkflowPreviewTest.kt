package dev.sluide.editors.githubactions

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.githubactions.RemoteReader
import dev.sluide.githubactions.RemoteSources
import dev.sluide.githubactions.RemoteText
import dev.sluide.githubactions.RepositoryFiles
import dev.sluide.githubactions.WorkflowParser
import dev.sluide.githubactions.WorkflowSources
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** When [WorkflowPreview] parses, which result it keeps and when it has its view render again; no WebEngine. */
class WorkflowPreviewTest {
    private val file = Path.of("/repo/.github/workflows/ci.yml")

    /** Work handed to the parsing thread and back to the FX thread, run by the test when it says so. */
    private val background = ArrayDeque<Runnable>()
    private val fxThread = ArrayDeque<Runnable>()
    private val parsed = mutableListOf<String>()
    private var rerenders = 0

    private val parser =
        WorkflowParser { _, text ->
            parsed += text
            if (text.startsWith("fail")) error("broken parser")
            if (text == "flaky" && parsed.count { it == text } == 1) error("timed out")
            job(text.trim())
        }

    private fun preview(): WorkflowPreview =
        WorkflowPreview(parser, background::addLast, fxThread::addLast).apply { attach({ rerenders++ }) { null } }

    private fun runBackground() {
        while (background.isNotEmpty()) background.removeFirst().run()
    }

    private fun runFx() {
        while (fxThread.isNotEmpty()) fxThread.removeFirst().run()
    }

    private fun WorkflowPreview.page(text: String) = checkNotNull(page(file, text, dark = false))

    private fun String?.isReading() = this != null && WorkflowPreview.READING in this && "class=\"mermaid" !in this

    private fun String?.isGraphOf(job: String) = this != null && "class=\"mermaid" in this && job in this

    @Test
    fun `the page says it reads the workflow, then the view renders again with the graph, which is kept`() {
        val preview = preview()

        assertTrue(preview.page("build").isReading())
        runBackground()
        assertEquals(0, rerenders, "only back on the FX thread")
        runFx()

        assertEquals(1, rerenders)
        assertTrue(preview.page("build").isGraphOf("build"))
        assertTrue(preview.page("build").isGraphOf("build"))
        assertEquals(listOf("build"), parsed)
    }

    @Test
    fun `the Mermaid export writes the graph shown and nothing else`(
        @TempDir dir: Path,
    ) {
        val preview = preview()
        val export = preview.exports.single()
        val target = dir.resolve("ci.mmd")

        assertFailsWith<IOException> { export.write(file, "build", target) }
        preview.page("build")
        assertFailsWith<IOException> { export.write(file, "build", target) }
        runBackground()
        runFx()

        export.write(file, "build", target)
        val mermaid = target.readText()
        assertTrue("flowchart LR" in mermaid && "build" in mermaid)
        assertFailsWith<IOException> { export.write(file, "other", target) }
        assertEquals(listOf("build"), parsed)
    }

    @Test
    fun `a text being parsed is not parsed again when the view asks once more`() {
        val preview = preview()

        preview.page("build")
        preview.page("build")
        runBackground()
        runFx()

        assertEquals(listOf("build"), parsed)
        assertEquals(1, rerenders)
    }

    @Test
    fun `only the latest text matters, an outdated one is skipped or its graph dropped`() {
        val preview = preview()

        preview.page("old")
        // The old text's parsing ran, the new one came before its result.
        background.removeFirst().run()
        preview.page("new")
        runBackground()
        runFx()

        assertEquals(listOf("old", "new"), parsed)
        assertEquals(1, rerenders)
        assertTrue(preview.page("new").isGraphOf("new"))

        assertNull(preview.page(file, "queued", dark = false))
        assertNull(preview.page(file, "newest", dark = false))
        runBackground()
        runFx()
        assertEquals(listOf("old", "new", "newest"), parsed, "the queued text was outdated before its turn")
        assertTrue(preview.page("newest").isGraphOf("newest"))
    }

    @Test
    fun `going back to a text whose graph is kept drops the result of the text in between`() {
        val preview = preview()
        preview.page("first")
        runBackground()
        runFx()

        preview.page("second")
        assertTrue(preview.page("first").isGraphOf("first"))
        runBackground()
        runFx()

        assertEquals(1, rerenders)
        assertTrue(preview.page("first").isGraphOf("first"))
    }

    @Test
    fun `a moved file is parsed again under its new name`() {
        val preview = preview()
        preview.page("build")
        runBackground()
        runFx()

        assertTrue(preview.page(file.resolveSibling("release.yml"), "build", dark = false).isReading())
        runBackground()
        runFx()
        assertEquals(listOf("build", "build"), parsed)
    }

    @Test
    fun `after detach nothing is parsed or rendered`() {
        val preview = preview()
        preview.page("build")

        preview.detach()
        runBackground()
        runFx()
        assertTrue(preview.page("other").isReading())
        runBackground()
        runFx()

        assertEquals(0, rerenders)
        assertTrue(parsed.isEmpty(), "the queued parsing saw it was outdated")
    }

    /** A parser that blocks on "slow" until [release] is counted down, recording whether it was interrupted. */
    private class BlockingParser : WorkflowParser {
        val blocked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val interrupted = AtomicBoolean(false)

        override fun parse(
            fileName: String,
            text: String,
        ): String {
            if (text == "slow") {
                blocked.countDown()
                try {
                    release.await(10, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    interrupted.set(true)
                }
            }
            return job(text)
        }
    }

    /** Remote sources whose readers block in [RemoteReader.read] (as on the wait for the trust) until [release]. */
    private class BlockingRemoteSources : RemoteSources {
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun reader(
            network: Boolean,
            cancelled: () -> Boolean,
        ) = RemoteReader {
            reading.countDown()
            release.await(10, TimeUnit.SECONDS)
            RemoteText.NotFetched
        }
    }

    /** A window whose only service is [sources]. */
    private fun hostWith(sources: RemoteSources): FileViewHost {
        val services = WindowServices().apply { register(RemoteSources::class.java, sources) }
        return object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }
    }

    @Test
    fun `a view whose remote reader waits holds up no other view's graph`() {
        // Locked like the WebEngine parser: the reader blocks outside the lock, between parses.
        val lock = Any()
        val parser =
            WorkflowParser { _, text -> synchronized(lock) { if (text == "remote") REMOTE else job(text) } }
        val sources = BlockingRemoteSources()
        val done = LinkedBlockingQueue<Runnable>()
        val waiting = WorkflowPreview(parser, runLater = done::put).apply { attach({}) { hostWith(sources) } }
        val other = WorkflowPreview(parser, runLater = done::put).apply { attach({}) { hostWith(sources) } }
        try {
            waiting.page(file, "remote", dark = false)
            assertTrue(sources.reading.await(5, TimeUnit.SECONDS))

            other.page(file, "local", dark = false)
            assertNotNull(done.poll(5, TimeUnit.SECONDS), "drawn while the other view's reader waits").run()
            assertTrue(other.page(file, "local", dark = false).isGraphOf("local"))
        } finally {
            sources.release.countDown()
            waiting.detach()
            other.detach()
        }
    }

    @Test
    fun `after detach a page parses nothing on the view's shut down thread`() {
        val executor = NamedThreads.single("Workflow graph test")
        val preview = WorkflowPreview(parser, executor, runLater = {}).apply { attach({}) { null } }

        preview.detach()

        assertTrue(preview.page("build").isReading(), "no RejectedExecutionException")
        assertTrue(executor.isShutdown)
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        assertTrue(parsed.isEmpty())
    }

    @Test
    fun `detach shuts the view's thread down and lets a running parse finish`() {
        val parser = BlockingParser()
        val executor = NamedThreads.single("Workflow graph test")
        val preview = WorkflowPreview(parser, executor, runLater = {}).apply { attach({}) { null } }
        preview.page(file, "slow", dark = false)
        assertTrue(parser.blocked.await(5, TimeUnit.SECONDS))

        preview.detach()

        assertTrue(executor.isShutdown)
        parser.release.countDown()
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        assertFalse(parser.interrupted.get(), "the running parse is not interrupted")
    }

    @Test
    fun `a parser that fails is tried once more right away, after that only an edit parses again`() {
        val preview = preview()

        preview.page("fail")
        runBackground()
        runFx()
        assertEquals(1, rerenders)
        val failed = preview.page("fail")
        assertTrue("The workflow parser failed: broken parser" in failed, failed)
        assertFalse("class=\"mermaid" in failed)

        // Tried once more right away; after that, edit the file or reopen it.
        runBackground()
        runFx()
        assertEquals(listOf("fail", "fail"), parsed)
        assertEquals(2, rerenders)
        assertTrue("The workflow parser failed: broken parser" in preview.page("fail"))
        assertTrue("The workflow parser failed: broken parser" in preview.page("fail"))
        runBackground()
        runFx()
        assertEquals(listOf("fail", "fail"), parsed, "no loop")
        assertEquals(2, rerenders)

        assertTrue(preview.page("fail, edited").isReading())
        repeat(3) {
            runBackground()
            runFx()
        }
        assertEquals(listOf("fail", "fail", "fail, edited", "fail, edited"), parsed, "an edit is tried twice again")
    }

    @Test
    fun `a parser that fails once draws the graph when tried once more`() {
        val preview = preview()

        preview.page("flaky")
        runBackground()
        runFx()
        assertTrue("The workflow parser failed: timed out" in preview.page("flaky"))
        runBackground()
        runFx()

        assertEquals(listOf("flaky", "flaky"), parsed)
        assertEquals(2, rerenders)
        assertTrue(preview.page("flaky").isGraphOf("flaky"))
    }

    private val reports = mutableListOf<String?>()

    private fun WorkflowPreview.shownGraph(text: String): WorkflowPreview {
        page(text)
        runBackground()
        runFx()
        assertTrue(page(text).isGraphOf(text.trim()))
        return this
    }

    @Test
    fun `while a graph is shown a new text keeps its page until its graph arrives`() {
        val preview = preview().shownGraph("build")

        assertNull(preview.page(file, "test", dark = false), "no note between two graphs")
        runBackground()
        assertNull(preview.page(file, "test", dark = false), "still parsing")
        runFx()

        assertEquals(2, rerenders)
        assertTrue(preview.page("test").isGraphOf("test"))
        assertEquals(listOf("build", "test"), parsed)
    }

    @Test
    fun `a parser that fails for a new text keeps the graph shown and reports the failure, a good text hides it`(
        @TempDir dir: Path,
    ) {
        val preview = preview()
        preview.onProblem { reports += it }
        preview.shownGraph("build")
        reports.clear()

        assertNull(preview.page(file, "fail", dark = false))
        repeat(2) {
            runBackground()
            runFx()
            assertNull(preview.page(file, "fail", dark = false), "the failure note is not shown over the graph")
        }

        assertEquals(listOf("build", "fail", "fail"), parsed, "tried once more, then kept")
        assertEquals("The workflow parser failed: broken parser", reports.last())
        // The view passes the text it gave to load, the failing one: the export writes the graph shown.
        preview.exports.single().write(file, "fail", dir.resolve("ci.mmd"))
        assertTrue("build" in dir.resolve("ci.mmd").readText(), "the graph shown can still be exported")

        assertNull(preview.page(file, "good", dark = false))
        runBackground()
        runFx()
        assertTrue(preview.page("good").isGraphOf("good"))
        assertNull(reports.last())
    }

    @Test
    fun `a parser that fails for a new text keeps the graph also when the view registered no report`() {
        val preview = preview().shownGraph("build")

        repeat(2) {
            assertNull(preview.page(file, "fail", dark = false))
            runBackground()
            runFx()
        }

        assertNull(preview.page(file, "fail", dark = false))
        assertEquals(listOf("build", "fail", "fail"), parsed)
    }

    @Test
    fun `without a graph shown the note and the failure stay as they are`() {
        val preview = preview()
        preview.onProblem { reports += it }

        assertTrue(preview.page("fail").isReading())
        repeat(2) {
            runBackground()
            runFx()
        }

        assertTrue("The workflow parser failed: broken parser" in preview.page("fail"))
        assertTrue(preview.page("fail, edited").isReading(), "the failure note is no graph to keep")
        assertEquals(emptyList(), reports.filterNotNull())
    }

    @Test
    fun `the graph loads Mermaid and then the workflow graph's stylesheet, the note while reading neither`() {
        val preview = preview()
        val reading = preview.page("build")
        runBackground()
        runFx()

        val styles = Jsoup.parse(preview.page("build")).select("style").map { it.data() }
        val mermaid = styles.indexOfFirst { "pre.mermaid svg .linked" in it }
        val graph = styles.indexOfFirst { "pre.mermaid .sluide-inputs" in it }
        assertTrue(mermaid in 1 until graph, "after the base and Mermaid's: $mermaid, $graph")
        assertFalse(".sluide-inputs" in reading || "renderDiagrams" in reading)
    }

    @Test
    fun `a workflow without jobs gives a note that is kept like a graph`() {
        val preview = preview()

        preview.page("")
        runBackground()
        runFx()

        assertTrue("No jobs in this workflow." in preview.page(""))
        assertTrue("No jobs in this workflow." in preview.page(""))
        assertEquals(listOf(""), parsed)
        assertEquals(1, rerenders)
    }

    @Test
    fun `a workflow with errors only shows a note with the errors`() {
        val withErrors =
            WorkflowParser { _, _ ->
                """{"schema": 1, "errors": [{"message": "Missing closing quote.", "line": 3, "column": 5}],
                "name": null, "events": [], "jobs": []}"""
            }
        val preview = WorkflowPreview(withErrors, background::addLast, fxThread::addLast).apply { attach({}) { null } }

        preview.page("broken")
        runBackground()
        runFx()

        val page = Jsoup.parse(preview.page("broken"))
        assertTrue(
            "Missing closing quote" in page.select("p.diagram-note").text(),
            page.select("p.diagram-note").text(),
        )
        assertTrue(page.select("pre.mermaid").isEmpty())
    }

    @Test
    fun `a text parsed twice, while its graph came meanwhile, renders once`() {
        val preview = preview()

        preview.page("a")
        preview.page("b")
        preview.page("a")
        runBackground()
        runFx()

        assertEquals(listOf("a", "a"), parsed, "b was outdated before its turn")
        assertEquals(1, rerenders)
        assertTrue(preview.page("a").isGraphOf("a"))
    }

    /** A repository in [repo] whose `ci.yml` calls `called.yml`; returns `ci.yml`. */
    private fun callingRepository(repo: Path): Path {
        val workflows = repo.resolve(".github/workflows").createDirectories()
        workflows.resolve("called.yml").writeText("called")
        return workflows.resolve("ci.yml")
    }

    @Test
    fun `references are read from the workflow's repository, their parser failures retry once like the workflow's`(
        @TempDir repo: Path,
    ) {
        val file = callingRepository(repo)
        val preview =
            WorkflowPreview(
                WorkflowParser { fileName, _ ->
                    parsed += fileName
                    if (fileName == "called.yml") error("broken parser") else CALLS
                },
                background::addLast,
                fxThread::addLast,
            ).apply { attach({ rerenders++ }) { null } }

        preview.page(file, "calls", dark = false)
        runBackground()
        runFx()

        assertEquals(listOf("ci.yml", "called.yml"), parsed)
        assertEquals(1, rerenders)
        assertTrue(
            "parser failed: broken parser" in checkNotNull(preview.page(file, "calls", dark = false)),
            "shown once",
        )
        runBackground()
        runFx()

        assertEquals(listOf("ci.yml", "called.yml", "ci.yml", "called.yml"), parsed, "parsed once more")
        assertEquals(2, rerenders)
        assertTrue(
            "parser failed: broken parser" in checkNotNull(preview.page(file, "calls", dark = false)),
            "then kept",
        )
        assertTrue(background.isEmpty())
    }

    @Test
    fun `a referenced file whose parser fails is no failure of the workflow, its graph is drawn like a fresh view does`(
        @TempDir repo: Path,
    ) {
        val file = callingRepository(repo)
        var breakCalled = false
        val preview =
            WorkflowPreview(
                WorkflowParser { fileName, _ ->
                    if (fileName == "called.yml" && breakCalled) error("broken parser") else CALLS
                },
                background::addLast,
                fxThread::addLast,
            ).apply { attach({ rerenders++ }) { null } }
        preview.onProblem { reports += it }
        preview.page(file, "calls", dark = false)
        runBackground()
        runFx()
        assertTrue(checkNotNull(preview.page(file, "calls", dark = false)).contains("class=\"mermaid"))
        breakCalled = true

        assertNull(preview.page(file, "calls, edited", dark = false))
        runBackground()
        runFx()
        assertTrue(
            "parser failed: broken parser" in checkNotNull(preview.page(file, "calls, edited", dark = false)),
            "shown once, as in a fresh view",
        )
        assertNull(
            preview.page(file, "calls, edited", dark = false),
            "it was a graph with a box: kept while parsed again",
        )
        runBackground()
        runFx()

        val kept = checkNotNull(preview.page(file, "calls, edited", dark = false))
        assertTrue("parser failed: broken parser" in kept && "class=\"mermaid" in kept, "kept")
        assertNull(preview.page(file, "calls, again", dark = false), "a graph with a box, so a newer text keeps it")
        assertEquals(emptyList(), reports.filterNotNull(), "no notice for a reference")
    }

    @Test
    fun `export and boxes act on the page shown, also while a failure graph of a newer text waits to be parsed again`(
        @TempDir repo: Path,
    ) {
        val file = callingRepository(repo)
        var breakCalled = false
        val opened = mutableListOf<Pair<Path, Int>>()
        val host =
            object : FileViewHost {
                override fun openFile(file: Path) = false

                override fun openFile(
                    file: Path,
                    line: Int,
                ): Boolean = opened.add(file to line)

                override fun openWebPage(uri: URI) {}
            }
        val preview =
            WorkflowPreview(
                WorkflowParser { fileName, _ ->
                    when {
                        fileName != "called.yml" -> CALLS
                        breakCalled -> error("broken parser")
                        else -> job("inner")
                    }
                },
                background::addLast,
                fxThread::addLast,
            ).apply { attach({ rerenders++ }) { null } }
        preview.page(file, "calls", dark = false)
        runBackground()
        runFx()
        val shown = checkNotNull(preview.page(file, "calls", dark = false))
        val links =
            Regex("data-node-links=\"([^\"]*)\"")
                .find(shown)
                ?.groupValues
                ?.get(1)
                .orEmpty()
                .split(" ")
        assertTrue(links.any { it.isNotEmpty() }, "the nested job's box links to its source")
        breakCalled = true
        assertNull(preview.page(file, "calls, edited", dark = false))
        runBackground()
        runFx()

        // The page now shows the graph of the new text with the failed box, which is parsed once more.
        assertTrue("parser failed: broken parser" in checkNotNull(preview.page(file, "calls, edited", dark = false)))
        links.forEach { preview.openNode(it, host) }
        val target = repo.resolve("ci.mmd")
        preview.exports.single().write(file, "calls, edited", target)

        assertEquals(emptyList(), opened, "the boxes of the old graph are not on the page")
        assertTrue("parser failed" in target.readText(), "the Mermaid is the graph shown")
    }

    @Test
    fun `an outdated text stops reading its references and its graph is not kept`(
        @TempDir repo: Path,
    ) {
        val file = callingRepository(repo)
        lateinit var preview: WorkflowPreview
        preview =
            WorkflowPreview(
                WorkflowParser { fileName, text ->
                    parsed += "$fileName: $text"
                    if (text == "calls") {
                        // Edited while this text is parsed.
                        preview.page(file, "edited", dark = false)
                        CALLS
                    } else {
                        job(text)
                    }
                },
                background::addLast,
                fxThread::addLast,
            ).apply { attach({ rerenders++ }) { null } }

        preview.page(file, "calls", dark = false)
        runBackground()
        runFx()

        assertEquals(listOf("ci.yml: calls", "ci.yml: edited"), parsed, "called.yml not parsed for the outdated text")
        assertEquals(1, rerenders)
        assertTrue(preview.page(file, "edited", dark = false).isGraphOf("edited"))
    }

    @Test
    fun `only workflows in a repository's workflows folder read references`() {
        assertIs<RepositoryFiles>(WorkflowPreview.sources(Path.of("/repo/.github/workflows/ci.yml")))
        assertSame(WorkflowSources.NONE, WorkflowPreview.sources(Path.of("/repo/workflows/ci.yml")))
        assertSame(WorkflowSources.NONE, WorkflowPreview.sources(Path.of("/repo/.github/ci.yml")))
    }

    private companion object {
        /** The parser's JSON for a workflow with a step using `acme/setup@v1`. */
        const val REMOTE =
            """{"schema": 1, "errors": [], "name": null, "events": [], "jobs": [{"id": "build", "name": null,
            "line": 3, "type": "job", "needs": [], "if": null, "runsOn": "ubuntu-latest", "matrix": null,
            "uses": null, "with": null, "secretsInherit": false,
            "steps": [{"id": null, "name": null, "line": 5, "uses": "acme/setup@v1", "run": null, "if": null}]}]}"""

        /** The parser's JSON for a workflow calling `./.github/workflows/called.yml`. */
        const val CALLS =
            """{"schema": 1, "errors": [], "events": [], "jobs": [{"id": "call", "type": "reusableWorkflowJob",
            "needs": [], "uses": "./.github/workflows/called.yml"}]}"""

        /** The parser's JSON for a workflow with one job named [id], none if it is blank. */
        fun job(id: String): String {
            val jobs =
                if (id.isEmpty()) {
                    ""
                } else {
                    """{"id": "$id", "name": null, "line": 3, "type": "job", "needs": [], "if": null,
                    "runsOn": "ubuntu-latest", "matrix": null, "uses": null, "with": null, "secretsInherit": false,
                    "steps": [{"id": null, "name": null, "line": 5, "uses": null, "run": "echo $id", "if": null}]}"""
                }
            return """{"schema": 1, "errors": [], "name": null, "events": [], "jobs": [$jobs]}"""
        }
    }
}
