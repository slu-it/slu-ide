package dev.sluide.editors.plantuml.preview

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.plantuml.engine.Diagram
import dev.sluide.editors.plantuml.engine.Rendering
import dev.sluide.editors.preview.LiveUpdate
import javafx.beans.property.ObjectProperty
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which page a PlantUML file's preview loads for a text, and when it keeps the one it shows. */
class PlantUmlPreviewTest {
    private val requests = mutableListOf<Pair<String, CompletableFuture<Rendering>>>()
    private val fxQueue = ArrayDeque<Runnable>()
    private var rerenders = 0

    @TempDir
    lateinit var dir: Path

    private val preview =
        PlantUmlPreview(
            { source, firstLine ->
                assertEquals(1, firstLine, "a file is numbered from its first line")
                CompletableFuture<Rendering>().also { requests += source to it }
            },
            fxQueue::addLast,
        ).apply { attach({ rerenders++ }) { null } }

    private fun arrive(
        source: String,
        rendering: Rendering = drawn,
    ) {
        requests.last { it.first == source }.second.complete(rendering)
        while (fxQueue.isNotEmpty()) fxQueue.removeFirst().run()
    }

    private val drawn = Rendering(listOf(Diagram.Drawn("<svg/>", "<svg/>")), false)

    /** The content of [page] (without the script): each top element as `tag.class: text`. */
    private fun content(page: String?): List<String> =
        Jsoup
            .parse(assertNotNull(page))
            .body()
            .children()
            .filter { it.normalName() != "script" }
            .map { "${it.normalName()}.${it.className()}: ${it.text()}" }

    private val diagrams = listOf("div.plantuml: ")
    private val drawing = listOf("p.diagram-note: ${PlantUmlHtml.DRAWING}")
    private val noBlock = listOf("p.diagram-note: ${PlantUmlHtml.NO_BLOCK}")

    private val first = "@startuml\nA -> B\n@enduml\n"
    private val second = "@startuml\nA -> C\n@enduml\n"

    @Test
    fun `an empty file shows nothing and a file without a block says so, neither is drawn`() {
        assertEquals(emptyList(), content(preview.page("", dark = false)))
        assertEquals(emptyList(), content(preview.page(" \n\t\n", dark = false)))
        assertEquals(noBlock, content(preview.page("A -> B\n", dark = false)))
        assertEquals(emptyList(), requests)
    }

    @Test
    fun `the first page says it is drawing, the rerender shows the diagrams`() {
        assertEquals(drawing, content(preview.page(first, dark = false)))
        assertEquals(listOf(first), requests.map { it.first })
        assertEquals(0, rerenders)

        arrive(first)

        assertEquals(1, rerenders)
        assertEquals(diagrams, content(preview.page(first, dark = true)))
    }

    @Test
    fun `while a later text is drawn the diagrams shown stay, other pages do not`() {
        preview.page(first, dark = false)
        arrive(first)
        preview.page(first, dark = false)

        assertNull(preview.page(second, dark = false), "the diagrams stay")
        arrive(second)
        assertEquals(diagrams, content(preview.page(second, dark = false)))

        assertEquals(noBlock, content(preview.page("A -> B\n", dark = false)))
        assertEquals(drawing, content(preview.page(first + "\n", dark = false)), "no diagrams shown to keep")
    }

    private val reports = mutableListOf<String?>()

    private fun failed(vararg messages: Pair<String, Int?>) =
        Rendering(messages.map { Diagram.Failed(it.first, it.second) }, false)

    @Test
    fun `it follows the unsaved text and loads itself`() {
        assertEquals(LiveUpdate.LOAD, preview.liveUpdate)
    }

    @Test
    fun `a text with a syntax error keeps the valid diagrams and reports it, a valid text hides the report`() {
        preview.onProblem { reports += it }
        preview.page(first, dark = false)
        arrive(first)
        preview.page(first, dark = false)
        assertEquals(emptyList(), reports.filterNotNull())

        assertNull(preview.page(second, dark = false))
        arrive(second, failed("Syntax Error?" to 2))
        assertNull(preview.page(second, dark = false), "the diagrams stay")
        assertEquals("Line 2: Syntax Error?", reports.last())

        val third = "@startuml\nA -> D\n@enduml\n"
        preview.page(third, dark = false)
        arrive(third)
        assertEquals(diagrams, content(preview.page(third, dark = false)))
        assertNull(reports.last())
    }

    @Test
    fun `a file opened with a syntax error shows the error page without a notice`() {
        preview.onProblem { reports += it }
        preview.page(first, dark = false)
        arrive(first, failed("Syntax Error?" to 2))

        assertEquals(listOf("div.plantuml: Line 2: Syntax Error?"), content(preview.page(first, dark = false)))
        assertEquals(emptyList(), reports.filterNotNull())
    }

    @Test
    fun `a failure while valid diagrams show keeps them also when the view registered no report`() {
        preview.page(first, dark = false)
        arrive(first)
        preview.page(first, dark = false)

        preview.page(second, dark = false)
        arrive(second, failed("Syntax Error?" to 2))

        assertNull(preview.page(second, dark = false))

        val unfinished = "@startuml\nA -> C\n"
        preview.page(unfinished, dark = false)
        arrive(unfinished, Rendering(emptyList(), false))
        assertNull(preview.page(unfinished, dark = false))
    }

    @Test
    fun `an error page shown does not count as a valid page to keep for the next failure`() {
        preview.onProblem { reports += it }
        preview.page(first, dark = false)
        arrive(first, failed("one" to 2))
        preview.page(first, dark = false)

        preview.page(second, dark = false)
        arrive(second, failed("two" to 3))

        assertEquals(listOf("div.plantuml: Line 3: two"), content(preview.page(second, dark = false)))
        assertEquals(emptyList(), reports.filterNotNull())
    }

    @Test
    fun `a text whose @start line has no @end line keeps the valid diagrams and says where the block starts`() {
        preview.onProblem { reports += it }
        preview.page(first, dark = false)
        arrive(first)
        preview.page(first, dark = false)

        val unfinished = "A -> B\n@startuml\nA -> C\n"
        preview.page(unfinished, dark = false)
        arrive(unfinished, Rendering(emptyList(), false))

        assertNull(preview.page(unfinished, dark = false))
        assertEquals("No @end… line for the @start… at line 2", reports.last())
    }

    @Test
    fun `when one of several diagrams fails the last fully valid page stays and the first failure is reported`() {
        preview.onProblem { reports += it }
        preview.page(first, dark = false)
        arrive(first)
        preview.page(first, dark = false)

        preview.page(second, dark = false)
        arrive(second, Rendering(listOf(Diagram.Drawn("<svg/>", "<svg/>"), Diagram.Failed("bad", 5)), false))

        assertNull(preview.page(second, dark = false))
        assertEquals("Line 5: bad", reports.last())
    }

    @Test
    fun `asking for a newer text cancels the drawing of the older one that waits`() {
        preview.page(first, dark = false)
        preview.page(second, dark = false)

        assertEquals(listOf(true, false), requests.map { it.second.isCancelled })
    }

    @Test
    fun `a rendering without diagrams counts as no block`() {
        preview.page(first, dark = false)
        arrive(first, Rendering(emptyList(), false))

        assertEquals(noBlock, content(preview.page(first, dark = false)))
        assertEquals(drawing, content(preview.page(second, dark = false)), "nothing to keep")
    }

    @Test
    fun `the drawings of the four most recent texts are kept`() {
        val texts = (0..4).map { "@startuml\nA -> B : $it\n@enduml\n" }
        for (text in texts) {
            preview.page(text, dark = false)
            arrive(text)
        }

        preview.page(texts[1], dark = false)
        assertEquals(texts, requests.map { it.first }, "kept")
        preview.page(texts[0], dark = false)
        assertEquals(texts + texts[0], requests.map { it.first }, "drawn again")
    }

    @Test
    fun `after detach a result is dropped and the view not rendered again`() {
        preview.page(first, dark = false)

        preview.detach()
        arrive(first)

        assertEquals(0, rerenders)
    }

    private val file = Path("/x/diagram.puml")

    @Test
    fun `an export uses the rendering the view holds and draws nothing again`() {
        preview.page(first, dark = false)
        arrive(first)
        val future =
            preview.exports
                .first()
                .choose(file, null, first)
                .toCompletableFuture()

        assertTrue(future.isDone)
        assertEquals(listOf(first), requests.map { it.first })
    }

    @Test
    fun `an export of a text the view does not hold is drawn also when the view has no host`() {
        val future =
            preview.exports
                .first()
                .choose(file, null, second)
                .toCompletableFuture()
        requests.last { it.first == second }.second.complete(drawn)
        while (fxQueue.isNotEmpty()) fxQueue.removeFirst().run()

        assertEquals(listOf(file.resolveSibling("diagram.svg")), future.get(10, TimeUnit.SECONDS)!!.targets(file))
    }

    @Test
    fun `an export of a text the view does not hold is a task of the window, nothing once the view is disposed`() {
        val lines = CopyOnWriteArrayList<String>()
        val tasks = BackgroundTasks.forTests { lines += it }
        val host =
            object : FileViewHost {
                override fun openFile(file: Path) = false

                override fun openWebPage(uri: URI) {}

                @Suppress("UNCHECKED_CAST")
                override fun <T : Any> windowService(type: Class<T>): T? =
                    if (type == BackgroundTasks::class.java) tasks as T else null
            }
        preview.attach({ rerenders++ }) { host }
        val future =
            preview.exports
                .first()
                .choose(file, null, second)
                .toCompletableFuture()
        assertTrue(lines.single().endsWith("started: Drawing diagram.puml for the export"), lines.toString())

        preview.detach()
        requests.last { it.first == second }.second.complete(drawn)
        while (fxQueue.isNotEmpty()) fxQueue.removeFirst().run()

        assertNull(future.get(10, TimeUnit.SECONDS))
    }

    /** The SVG file the export of [text] writes, through the first Export item. */
    private fun exportedSvg(text: String): String {
        val target = dir.resolve("diagram.puml")
        val export =
            preview.exports
                .first()
                .choose(target, null, text)
                .toCompletableFuture()
                .get(10, TimeUnit.SECONDS)!!
        val targets = export.targets(target)
        assertEquals(listOf(dir.resolve("diagram.svg")), targets, "the export has a diagram to write")
        export.write(target, text, targets.first())
        return dir.resolve("diagram.svg").readText()
    }

    @Test
    fun `an export of a text that kept the last valid page writes that page, a valid update its own text`() {
        preview.page(first, dark = false)
        arrive(first, Rendering(listOf(Diagram.Drawn("<svg>first", "<svg>first")), false))
        preview.page(first, dark = false)
        preview.page(second, dark = false)
        arrive(second, failed("Syntax Error?" to 2))
        assertNull(preview.page(second, dark = false))

        assertEquals("<svg>first", exportedSvg(second))

        val third = "@startuml\nA -> D\n@enduml\n"
        preview.page(third, dark = false)
        arrive(third, Rendering(listOf(Diagram.Drawn("<svg>third", "<svg>third")), false))
        preview.page(third, dark = false)
        assertEquals("<svg>third", exportedSvg(third))
        // The page of `third` replaced the kept one: `second` stands for its own failed rendering again.
        val target = dir.resolve("diagram.puml")
        val again =
            preview.exports
                .first()
                .choose(target, null, second)
                .toCompletableFuture()
                .get(10, TimeUnit.SECONDS)!!
        assertEquals(emptyList(), again.targets(target), "no diagram of the first or the third text")
        // A text the page did not keep is drawn as it is, also while a valid page of another text shows.
        val fourth = "@startuml\nA -> E\n@enduml\n"
        preview.exports
            .first()
            .choose(file, null, fourth)
        assertEquals(fourth, requests.last().first)
        // The invalid text is no longer the one the page stands for.
        assertEquals(listOf(first, second, third, fourth), requests.map { it.first })
    }

    @Test
    fun `an export of a text without an end line writes the last valid page`() {
        val open = "@startuml\nA -> C\n"
        preview.page(first, dark = false)
        arrive(first, Rendering(listOf(Diagram.Drawn("<svg>first", "<svg>first")), false))
        preview.page(first, dark = false)
        preview.page(open, dark = false)
        arrive(open, Rendering(emptyList(), false))
        assertNull(preview.page(open, dark = false))

        assertEquals("<svg>first", exportedSvg(open))
    }

    @ParameterizedTest
    @CsvSource(
        "DEFAULT, false, <svg>light",
        "DEFAULT, true, <svg>dark",
        "LIGHT, true, <svg>light",
        "LIGHT, false, <svg>light",
        "DARK, false, <svg>dark",
        "DARK, true, <svg>dark",
    )
    fun `the SVG export writes the variant of the diagram theme, Default the app's scheme as the view last said`(
        theme: String,
        appDark: Boolean,
        expected: String,
    ) {
        preview.page(first, dark = false)
        arrive(first, Rendering(listOf(Diagram.Drawn("<svg>light", "<svg>dark")), false))
        preview.themed(appDark, null)
        @Suppress("UNCHECKED_CAST")
        (preview.choices.single().selected as ObjectProperty<DiagramTheme>).value = DiagramTheme.valueOf(theme)
        val target = dir.resolve("diagram.puml")

        val export =
            preview.exports
                .first()
                .choose(target, null, first)
                .toCompletableFuture()
                .get()!!
        export.write(target, first, export.targets(target).first())

        assertEquals(expected, dir.resolve("diagram.svg").readText())
    }
}
