package dev.sluide.editors.asciidoc.engine

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AsciidocDiagramsTest {
    @TempDir
    lateinit var root: Path

    private fun convert(text: String) = engine.convert(text, root.resolve("main.adoc"), root)

    @Test
    fun `the diagram forms become markers and blocks with their lines`() {
        val text =
            """
            = Diagrams

            [plantuml]
            ----
            Alice -> Bob: <hi> & bye
            ----

            [mermaid]
            ....
            graph TD; A-->B
            ....

            [source,Mermaid]
            ----
            graph LR; X-->Y
            ----

            .A titled one
            [plantuml,target=x,format=svg]
            ----
            Bob -> Alice
            ----

            [source,puml]
            ----
            A -> B
            ----

            [source,mermaid]
            graph TD
            A-->B

            [plantuml]
             Carol -> Dave

            ```mermaid
            graph LR; P-->Q
            ```

            [source,plantuml]
            --
            E -> F
            --
            """.trimIndent()

        val result = convert(text)

        assertEquals(
            listOf(
                DiagramBlock("plantuml", "Alice -> Bob: <hi> & bye", 3, 4),
                DiagramBlock("mermaid", "graph TD; A-->B", 8, 9),
                DiagramBlock("mermaid", "graph LR; X-->Y", 13, 14),
                DiagramBlock("plantuml", "Bob -> Alice", 19, 20),
                DiagramBlock("puml", "A -> B", 24, 25),
                // A paragraph's code starts on its first line; a fence and an open block start after the delimiter.
                DiagramBlock("mermaid", "graph TD\nA-->B", 29, 29),
                DiagramBlock("plantuml", "Carol -> Dave", 33, 33),
                DiagramBlock("mermaid", "graph LR; P-->Q", 35, 36),
                DiagramBlock("plantuml", "E -> F", 40, 41),
            ),
            result.diagrams,
        )
        val markers = page(result).select("pre[data-asciidoc-diagram]")
        assertEquals(
            listOf(
                "plantuml 3",
                "mermaid 8",
                "mermaid 13",
                "plantuml 19",
                "puml 24",
                "mermaid 29",
                "plantuml 33",
                "mermaid 35",
                "plantuml 40",
            ),
            markers.map { "${it.attr("data-asciidoc-diagram")} ${it.attr("data-line")}" },
        )
        assertEquals(result.diagrams.map { it.code }, markers.map { it.wholeText() })
        assertEquals(
            """<pre data-asciidoc-diagram="plantuml" data-line="3">Alice -&gt; Bob: &lt;hi&gt; &amp; bye</pre>""",
            markers.first()!!.outerHtml(),
        )
        assertEquals(0, page(result).select("div.listingblock, div.literalblock, div.title").size, result.body)
    }

    @Test
    fun `other listings and blocks styled as a diagram stay what they are`() {
        val text =
            """
            [source,kotlin]
            ----
            val x = 1
            ----

            [ditaa]
            ----
            +--+
            ----

            [source]
            ----
            no language
            ----

            [listing,language=mermaid]
            ----
            graph TD; A-->B
            ----

             literal by indent

            [plantuml]
            A paragraph.

            [mermaid]
            ====
            An example.
            ====

            [mermaid]
            '''
            """.trimIndent()

        val result = convert(text)

        assertEquals(emptyList(), result.diagrams)
        assertEquals(4, page(result).select("div.listingblock").size, result.body)
        assertEquals(1, page(result).select("div.literalblock").size, result.body)
        assertEquals(1, page(result).select("div.exampleblock").size, result.body)
        assertTrue("A paragraph." in result.body, result.body)
    }

    @Test
    fun `diagrams in lists, examples, includes and descriptions are found in page order`() {
        root
            .resolve(
                "diagram.adoc",
            ).writeText("[mermaid]\n----\ngraph TD; I-->J\n----\n\n[plantuml]\n----\nK -> L\n----\n")
        val text =
            """
            * item
            +
            [plantuml]
            ----
            A -> B
            ----

            ====
            [mermaid]
            ----
            graph TD; C-->D
            ----
            ====

            include::diagram.adoc[]

            term:: A description
            +
            [plantuml]
            ----
            C -> D
            ----
            alone::
            """.trimIndent()

        val result = convert(text)

        assertEquals(
            listOf(
                DiagramBlock("plantuml", "A -> B", 3, 4),
                DiagramBlock("mermaid", "graph TD; C-->D", 9, 10),
                // An included diagram's code starts, as far as the main file tells, on the include line.
                DiagramBlock("mermaid", "graph TD; I-->J", 14, 14),
                DiagramBlock("plantuml", "K -> L", 14, 14),
                DiagramBlock("plantuml", "C -> D", 19, 20),
            ),
            result.diagrams,
        )
        assertEquals(5, page(result).select("pre[data-asciidoc-diagram]").size, result.body)
    }

    companion object {
        private lateinit var engine: AsciidocEngine

        @BeforeAll
        @JvmStatic
        fun start() {
            engine = startedEngine()
        }

        @AfterAll
        @JvmStatic
        fun close() = engine.close()
    }
}
