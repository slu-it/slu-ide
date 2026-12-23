package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.plantuml.engine.Diagram
import dev.sluide.editors.plantuml.engine.PlantUml
import dev.sluide.editors.plantuml.engine.Rendering
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.text
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * PlantUML fences of a Markdown page ([PlantUmlFenceRenderer], [PlantUmlFences]): where they are drawn, from which
 * source, with which lines. The page is built by hand from HTML and fence blocks, as a Markdown renderer hands them to
 * the session (lines as `FenceBlock` documents: the opening line 0-based, the first content line 1-based).
 */
class PlantUmlFencesTest {
    /** What the page asked for: each source with its first line. */
    private val asked = mutableListOf<Pair<String, Int>>()

    /** The renderings that are there; any other is pending. */
    private val drawn = mutableMapOf<String, Rendering>()

    /**
     * As `DiagramRenders.get`: the renderings that are [drawn], others pending; a source with a line `bad` fails on
     * that line, numbered from the first line as the engine numbers it.
     */
    private val diagrams =
        PlantUmlFences(
            { source, firstLine ->
                asked += source to firstLine
                val bad = source.lines().indexOf("bad")
                if (bad < 0) drawn[source] else Rendering(listOf(Diagram.Failed("Syntax?", firstLine + bad)), false)
            },
            { source, firstLine -> checkNotNull(drawn[source]) { "no drawing for $source at $firstLine" } },
            {},
        )

    /** A fence that opens on the 0-based [line] and has its first content line [first] (1-based). */
    private fun fence(
        code: String,
        line: Int,
        first: Int = line + 2,
    ) = FenceBlock("plantuml", code, line, first, "Line")

    /** The page of [parts] (HTML as it is, fences as their placeholders), unprocessed. */
    private fun page(
        vararg parts: Any,
        session: FenceSession = diagrams,
    ): Element =
        Jsoup
            .parseBodyFragment(
                parts.joinToString("\n\n") { if (it is FenceBlock) session.placeholder(it) else it.toString() },
            ).body()

    /** The page of [parts] after the session's insert. */
    private fun body(
        vararg parts: Any,
        session: FenceSession = diagrams,
    ): Element = page(*parts, session = session).also(session::insert)

    /** The texts of the error boxes in [body]. */
    private fun errors(body: Element) = body.select("pre.plantuml-error").map { it.text() }

    private fun rendering(name: String) =
        Rendering(listOf(Diagram.Drawn("<svg>$name</svg>", "<svg>$name dark</svg>")), false)

    /** The SVG of [image], decoded from its `data:` URI. */
    private fun svg(image: Element): String {
        val src = image.attr("src")
        val prefix = "data:image/svg+xml;base64,"
        assertTrue(src.startsWith(prefix), src)
        return String(Base64.getDecoder().decode(src.removePrefix(prefix)), Charsets.UTF_8)
    }

    /** The SVGs of the images in [element]. */
    private fun svgs(element: Element): List<String> = element.select("img").map(::svg)

    private val wrapped = "@startuml\nA -> B\n@enduml\n"

    @Test
    fun `a fence with its rendering is the diagram in place, with the fence's line`() {
        drawn[wrapped] = rendering("one")

        val body = body("<p>Intro</p>", fence("A -> B\n", 2), "<p>After</p>")

        val diagram = body.select("div.plantuml").single()
        assertEquals("2", diagram.attr("data-line"))
        assertEquals(listOf("<svg>one</svg>", "<svg>one dark</svg>"), svgs(diagram))
        assertEquals(listOf("p", "div", "p"), body.children().map { it.tagName() })
        assertTrue(body.select("pre, code").isEmpty(), "no code block")
    }

    @Test
    fun `a fence whose drawing is pending says so, with the fence's line`() {
        val body = body("<h1>Title</h1>", fence("A -> B\n", 2))

        val note = body.select("p.diagram-note").single()
        assertEquals(PlantUmlHtml.DRAWING, note.text())
        assertEquals("2", note.attr("data-line"))
        assertEquals(listOf(wrapped), asked.map { it.first })
    }

    @Test
    fun `several fences each draw, in order, a block of their own is not wrapped`() {
        val own = "@startmindmap\n* root\n@endmindmap\n"
        drawn[wrapped] = rendering("one")
        drawn[own] = rendering("two")

        val body = body(fence("A -> B\n", 0), fence(own, 4), fence("C -> D\nbad\n", 10))

        assertEquals(listOf(wrapped, own, "@startuml\nC -> D\nbad\n@enduml\n"), asked.map { it.first })
        assertEquals(listOf("0", "4", "10"), body.children().map { it.attr("data-line") })
        assertEquals(listOf("<svg>one</svg>", "<svg>two</svg>"), body.select("img.plantuml-light").map(::svg))
        assertEquals(listOf("Line 13: Syntax?"), errors(body))
    }

    @Test
    fun `a fence without a block, and one the engine gave up on, are reported with their lines`() {
        val noBlock = "@startuml\nA -> B\n"
        drawn[noBlock] = Rendering(emptyList(), false)
        drawn[wrapped] = Rendering(listOf(Diagram.Failed("Drawing took longer than 20 s", null)), false)

        val problems = diagrams.insert(page(fence("A -> B\n", 6), fence(noBlock, 9)))

        assertEquals(
            listOf(
                "PlantUML diagram (line 7) could not be drawn: Drawing took longer than 20 s",
                "PlantUML diagram (line 10) could not be drawn: no @start…/@end… block",
            ),
            problems,
        )
    }

    @Test
    fun `a fence moved by an edit above it is not drawn again, its error names its new line`() {
        assertEquals(listOf("Line 4: Syntax?"), errors(body(fence("bad\n", 2))))

        val moved = page("<p>More</p>", fence("bad\n", 3))
        val problems = diagrams.insert(moved)

        assertEquals(listOf("Line 5: Syntax?"), errors(moved))
        assertEquals(listOf("PlantUML diagram (line 5) could not be drawn: Syntax?"), problems)

        assertEquals(setOf(1), asked.map { it.second }.toSet(), "every source is drawn from its first line")
    }

    @Test
    fun `a session renders its page again when a drawing arrives, until it is closed`() {
        val arrived = CompletableFuture<Rendering>()
        var rerenders = 0

        // A future of its own per drawing, as the engine gives: closing a session cancels its pending ones.
        fun session() =
            PlantUmlFenceRenderer {
                _,
                _,
                ->
                arrived.thenApply { it }
            }.session({ rerenders++ }, Runnable::run)

        fun insertFence(session: FenceSession) =
            session.insert(Jsoup.parseBodyFragment(session.placeholder(fence("A -> B\n", 0))).body())
        val closed = session()
        insertFence(closed)
        closed.close()
        arrived.complete(rendering("late"))
        assertEquals(0, rerenders, "no rerender after close")

        val open = session()
        insertFence(open)
        assertEquals(1, rerenders, "the drawing is already there: one rerender for the open session")
    }

    @Test
    fun `the file's HTML cannot pose as a fence's placeholder`() {
        drawn[wrapped] = rendering("one")

        // What a placeholder's class would be if it had no random part.
        val body = body("<div class=\"plantuml-fence-null-0\">forged</div>", fence("A -> B\n", 2))

        assertEquals(listOf("forged", ""), body.children().map { it.text() })
        assertEquals(1, body.child(1).select("img.plantuml-light").size)
    }

    @Test
    fun `insert reports failed diagrams as the export does, the fences load PlantUML's stylesheet`() {
        val body = page(fence("C -> D\nbad\n", 0))

        assertEquals(listOf("PlantUML diagram (line 3) could not be drawn: Syntax?"), diagrams.insert(body))
        val assets = PlantUmlFenceRenderer().session({}, Runnable::run).assets()
        assertEquals(
            listOf(PageAsset("/dev/sluide/editors/plantuml/preview/plantuml.css", PageAsset.Kind.STYLE)),
            assets,
        )
        assertTrue(".plantuml-diagram img" in assets.single().text())
    }

    @Test
    fun `a fence the file's HTML swallows is not drawn`() {
        // An unclosed `<textarea>` in a paragraph takes the rest of the page as its text, also the fence's placeholder.
        val body = body("<p>Text <textarea>", fence("A -> B\n", 2))

        assertTrue(body.select(".plantuml, .diagram-note").isEmpty())
        assertEquals(emptyList(), asked)
    }

    @Test
    fun `an empty fence is not drawn by the renderer, a fence with text is`() {
        val renderer = PlantUmlFenceRenderer()

        assertFalse(renderer.draws(fence("", 0)))
        assertFalse(renderer.draws(fence("  \n", 0)))
        assertTrue(renderer.draws(fence("A -> B\n", 0)))
        assertEquals(setOf("plantuml", "puml"), renderer.languages)
    }

    @Test
    fun `the renderer's sessions draw through its registry as the app builds it`() {
        val renderer = PlantUmlFenceRenderer { _, _ -> CompletableFuture.completedFuture(rendering("x")) }
        val sessions = FenceRenderers(listOf(renderer)).sessions({}, Runnable::run)
        val block = fence("A -> B\n", 0)
        val page = Jsoup.parseBodyFragment(checkNotNull(sessions.sessionFor(block)).placeholder(block)).body()

        assertEquals(emptyList(), sessions.drawAll(page))
        assertEquals(listOf("<svg>x</svg>", "<svg>x dark</svg>"), svgs(page))
    }

    @Test
    fun `a fence with a start line but no end line says it has no block`() {
        // The real engine: PlantUML makes no block without an @end line, so the rendering has no diagram.
        val engine = realEngine()

        val body = body("<h1>Notes</h1>", fence("@startuml\nAlice -> Bob\n", 2), session = engine)

        val note = body.select("p.diagram-note").single()
        assertEquals(PlantUmlHtml.NO_BLOCK_IN_FENCE, note.text())
        assertEquals("2", note.attr("data-line"))
        assertTrue(body.select(".plantuml").isEmpty())
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "A -> B\\nB -> A\\nthis is no diagram\\n",
            "@startuml\\nA -> B\\nthis is no diagram\\n@enduml\\n",
        ],
    )
    fun `an error names the line in the page's text, of a wrapped fence too`(content: String) {
        // The real engine, so that the line is PlantUML's own. The fence opens on line 10 (0-based 9): its third
        // content line is line 13.
        val engine = realEngine()

        val body = body(fence(content.replace("\\n", "\n"), 9, first = 11), session = engine)

        val error = body.select("pre.plantuml-error").single()
        assertTrue(error.text().startsWith("Line 13: "), error.text())
    }

    @Test
    fun `a fence's source only reaches the page as the engine's drawing`() {
        val hostile = "A -> B : </div></pre><script>alert(1)</script><img src=x onerror=alert(2)>\n"
        val source = "@startuml\n$hostile@enduml\n"
        drawn[source] = rendering("safe")

        val body = body(fence(hostile, 0))

        assertEquals(listOf(source), asked.map { it.first })
        assertTrue(body.select("script, [onerror]").isEmpty())
        assertTrue("alert" !in body.outerHtml(), body.outerHtml())
        assertEquals(listOf("<svg>safe</svg>", "<svg>safe dark</svg>"), svgs(body))
    }

    /** The figures of [body] (ADR 0219): each element's name and what identifies it, its first image or its source. */
    private fun figures(body: Element): List<Pair<String, String>> =
        body.select("[data-figure]").map {
            it.normalName() to (it.selectFirst("img")?.attr("src") ?: it.attr("data-source"))
        }

    @Test
    fun `a fence keeps its place among the page's figures while it is edited into one without a block and back`() {
        val noBlock = "@startuml\nA -> B\n@endum\n"
        drawn[wrapped] = rendering("one")
        drawn[noBlock] = Rendering(emptyList(), false)
        drawn["@startuml\nC -> D\n@enduml\n"] = rendering("two")
        val other = fence("C -> D\n", 6)
        val before = figures(body(fence(wrapped, 0), other))
        assertEquals(listOf("div", "div"), before.map { it.first })

        val broken = figures(body(fence(noBlock, 0), other))

        assertEquals(listOf("p", "div"), broken.map { it.first })
        assertEquals(before[1], broken[1])
        assertEquals(1, body(fence(noBlock, 0), other).select("[data-source]").size, "an image identifies the drawing")
        assertEquals(before, figures(body(fence(wrapped, 0), other)))
    }

    @Test
    fun `figures without a drawing are told apart by their fence's source, which is not in the page`() {
        val noBlock = "@startuml\nsecret\n"
        drawn[noBlock] = Rendering(emptyList(), false)
        drawn["$noBlock "] = Rendering(emptyList(), false)
        val failed = "@startuml\nsecret\nbad\nbad\n@enduml\n"

        val body =
            body(
                fence(noBlock, 0),
                fence("$noBlock ", 4),
                fence("secret\n", 8),
                fence(failed, 12),
                fence(noBlock, 0),
            )

        val ids = figures(body).map { it.second }
        assertEquals(listOf("p", "p", "p", "pre", "p"), figures(body).map { it.first })
        assertTrue(ids.none { it.isEmpty() || "secret" in it }, "$ids")
        assertEquals(4, ids.toSet().size, "$ids")
        assertEquals(ids.first(), ids.last())
    }

    @Test
    fun `the failed diagrams of one fence are told apart`() {
        val rendering = Rendering(listOf(Diagram.Failed("No", null), Diagram.Failed("No", null)), false)
        drawn[wrapped] = rendering

        assertEquals(2, figures(body(fence(wrapped, 0))).toSet().size)
    }

    @Test
    fun `an error kept while the edited fence is drawn stays the same figure`() {
        drawn[wrapped] = Rendering(listOf(Diagram.Failed("No", null)), false)
        val before = figures(body(fence(wrapped, 0)))
        assertEquals(listOf("pre"), before.map { it.first })

        assertEquals(before, figures(body(fence("A -> B : edited\n", 0))))
    }

    @Test
    fun `an export has no figures to maximize`() {
        drawn[wrapped] = Rendering(rendering("one").diagrams + Diagram.Failed("No", 2), false)
        val page = page(fence(wrapped, 0))

        val problems = diagrams.drawAll(page)

        assertEquals(listOf("PlantUML diagram (line 3) could not be drawn: No"), problems)
        assertEquals(1, page.select("pre.plantuml-error").size)
        assertEquals(
            emptyList(),
            page.select("*").flatMap { it.attributes().map { a -> a.key } }.filter {
                "figure" in
                    it
            },
        )
        assertTrue(page.select("[data-source]").isEmpty())
    }

    @Test
    fun `an export leaves what other sessions inserted as it is`() {
        drawn[wrapped] = rendering("one")
        // As MermaidFences', which draws from it after this session, here with a figure's marks too.
        val foreign =
            "<pre class=\"mermaid\" data-source=\"graph LR\" data-line=\"0\" data-figure=\"svg\"" +
                " data-figure-failed=\"p\">graph LR</pre>"
        val page = page(foreign, fence(wrapped, 4))

        diagrams.drawAll(page)

        assertEquals(foreign, page.select("pre.mermaid").outerHtml())
        assertEquals(1, page.select("div.plantuml").size)
    }

    @Test
    fun `an edited fence shows its previous drawing while its new text is drawn`() {
        drawn[wrapped] = rendering("old")
        body("<p>Intro</p>", fence("A -> B\n", 2), fence("C -> D\n", 6))

        val body = body("<p>Intro</p>", fence("A -> B : edited\n", 2), fence("C -> D\n", 6))

        assertEquals(listOf("<svg>old</svg>"), body.select("img.plantuml-light").map(::svg))
        assertEquals(listOf("2", "6"), body.select("div.plantuml, p.diagram-note").map { it.attr("data-line") })
        assertTrue("@startuml\nA -> B : edited\n@enduml\n" in asked.map { it.first }, "its new text is drawn")
    }

    @Test
    fun `an edited fence keeps its previous drawing when its page is built again before the new one is there`() {
        drawn[wrapped] = rendering("old")
        body(fence("A -> B\n", 0))
        body(fence("A -> B : edited\n", 0))

        val again = body(fence("A -> B : edited\n", 0))

        assertEquals(listOf("<svg>old</svg>"), again.select("img.plantuml-light").map(::svg))
    }

    @Test
    fun `an edited fence keeps the latest drawing shown in its place, not an older one`() {
        drawn[wrapped] = rendering("first")
        body(fence("A -> B\n", 0))
        drawn["@startuml\nA -> B : second\n@enduml\n"] = rendering("second")
        body(fence("A -> B : second\n", 0))

        val body = body(fence("A -> B : third\n", 0))

        assertEquals(listOf("<svg>second</svg>"), body.select("img.plantuml-light").map(::svg))
    }

    @Test
    fun `of two fences edited at once, the second keeps its previous drawing when the first one's new drawing comes`() {
        drawn[wrapped] = rendering("old one")
        drawn["@startuml\nC -> D\n@enduml\n"] = rendering("old two")
        body(fence("A -> B\n", 0), fence("C -> D\n", 4))
        body(fence("A -> B : edited\n", 0), fence("C -> D : edited\n", 4))
        drawn["@startuml\nA -> B : edited\n@enduml\n"] = rendering("new one")

        val body = body(fence("A -> B : edited\n", 0), fence("C -> D : edited\n", 4))

        assertEquals(listOf("<svg>new one</svg>", "<svg>old two</svg>"), body.select("img.plantuml-light").map(::svg))
    }

    @Test
    fun `a fence the file's HTML swallowed still counts, so that an edited fence after it keeps its drawing`() {
        drawn["@startuml\nC -> D\n@enduml\n"] = rendering("old")

        // The first fence's placeholder is in the textarea's text, which ends before the second fence.
        fun markdown(second: String) =
            body("<p>Text <textarea>", fence("A -> B\n", 2), "End </textarea></p>", fence("$second\n", 8))
        markdown("C -> D")

        val body = markdown("C -> D : edited")

        assertEquals(listOf("<svg>old</svg>"), body.select("img.plantuml-light").map(::svg))
    }

    @Test
    fun `an edited fence says it is drawn when fences were added or removed`() {
        drawn[wrapped] = rendering("old")
        body(fence("A -> B\n", 0))

        val body = body(fence("A -> B : edited\n", 0), fence("E -> F\n", 4))

        assertTrue(body.select("img").isEmpty())
        assertEquals(2, body.select("p.diagram-note").size)
    }

    @Test
    fun `a new fence where another was says it is drawn when the other's text is still on the page`() {
        drawn[wrapped] = rendering("old")
        body(fence("A -> B\n", 0), fence("X -> Y\n", 4))

        // A new fence above: the old one moved to second place.
        val body = body(fence("N -> M\n", 0), fence("A -> B\n", 4))

        assertEquals(PlantUmlHtml.DRAWING, body.child(0).text())
        assertEquals(listOf("<svg>old</svg>"), body.child(1).select("img.plantuml-light").map(::svg))
    }

    /** One view's session drawing with the real engine, waiting for each drawing. */
    private fun realEngine(): FenceSession {
        fun draw(
            source: String,
            firstLine: Int,
        ) = PlantUml.shared.render(source, firstLine).get(30, TimeUnit.SECONDS)
        return PlantUmlFences(::draw, ::draw, {})
    }
}
