package dev.sluide.ide.editors

import dev.sluide.editors.mermaidrendering.MermaidAssets
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Markdown with the app's real fence renderers: a ` ```mermaid ` fence reaches Mermaid's renderer through the fence
 * registry (`markdown-editor` and `mermaid-editor` know nothing of each other).
 */
class MarkdownMermaidTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `a mermaid fence is a diagram for the page's script, and its page loads Mermaid`() {
        val session = TestFences.rendering().session({}, Runnable::run)

        fun page(markdown: String) = Jsoup.parseBodyFragment(session.body(markdown, dir, "L")).body()

        val withDiagram = page("Intro\n\n```mermaid\ngraph TD; A-->B<script>\n```\n")
        session.insert(withDiagram)

        val diagram = withDiagram.selectFirst("pre.mermaid")
        assertEquals("graph TD; A-->B<script>\n", diagram?.attr("data-source"))
        assertEquals("2", diagram?.attr("data-line"))
        assertEquals("pre.mermaid > svg", diagram?.attr("data-figure"), "a figure, though the sanitiser knows no marks")
        assertEquals(MermaidAssets.all, session.assets())

        session.insert(page("```kotlin\nval x = 1\n```\n"))
        assertEquals(emptyList(), session.assets(), "only a page with a diagram loads Mermaid")
    }
}
