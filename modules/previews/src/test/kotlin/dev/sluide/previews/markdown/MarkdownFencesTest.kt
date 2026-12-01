package dev.sluide.previews.markdown

import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.previews.TestHighlighters
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fences in Markdown pages: drawn by the session of the renderer of their language, else highlighted code. */
class MarkdownFencesTest {
    @TempDir
    lateinit var dir: Path

    private val fake = FakeFenceRenderer()

    private val sessions by lazy { fake.registry().sessions({}, Runnable::run) }

    @Test
    fun `a fence a renderer draws is its session's placeholder, sanitised before the session inserts into the page`() {
        val markdown = "# Title\n\n```fake title=\"x\"\nA -> B\n```\n\nAfter\n"

        val page = Jsoup.parse(MarkdownRenderer.render(markdown, dir, TestHighlighters.lookup, fences = sessions))

        val session = fake.sessions.single()
        assertEquals(listOf(FenceBlock("fake", "A -> B\n", 2, 4, "Line")), session.blocks)
        val inserted = Jsoup.parseBodyFragment(session.inserted.single())
        assertEquals(listOf("A -> B"), inserted.select("div.fake").map { it.text() })
        assertTrue(inserted.select("[onclick]").isEmpty(), "sanitised before")
        assertTrue(inserted.select("div.fake [data-o]").isEmpty(), "no text runs in the fence")
        assertEquals(listOf("drawn A -> B"), page.select("p.drawn").map { it.text() })
        assertEquals(listOf("Title", "After"), page.select("span[data-o]").map { it.text() })
    }

    @ParameterizedTest
    @ValueSource(strings = ["fake", "FAKE", "Fake title=\"x\""])
    fun `a fence is the renderer's by its language, whatever the case and the rest of its info string`(info: String) {
        MarkdownRenderer.body("```$info\nA -> B\n```\n", dir, TestHighlighters.lookup, fences = sessions)

        assertEquals(listOf(FenceBlock("fake", "A -> B\n", 0, 2, "Line")), fake.sessions.single().blocks)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            // The fence's opening line, 0-based, after a list item, in a block quote, after front matter.
            "- item\\n\\n  ```fake\\n  bad\\n  ```\\n|2",
            "> quote\\n>\\n> ```fake\\n> bad\\n> ```\\n|2",
            "---\\ntitle: x\\n---\\n\\n```fake\\nbad\\n```\\n|4",
        ],
    )
    fun `a fence in a list, a block quote or after front matter keeps the file's lines`(
        written: String,
        line: Int,
    ) {
        MarkdownRenderer.body(
            written.replace("\\n", "\n"),
            dir,
            TestHighlighters.lookup,
            frontMatter = true,
            fences = sessions,
        )

        // The first content line is the fence's line after the opening one, 1-based.
        assertEquals(listOf(FenceBlock("fake", "bad\n", line, line + 2, "Line")), fake.sessions.single().blocks)
    }

    @Test
    fun `a fence its renderer does not draw, or of no renderer, is highlighted code, plain without a highlighter`() {
        val markdown = "```fake\nskip\n```\n\n```kotlin\nval x = 1\n```\n\n```nothing\nval y\n```\n"

        val body = MarkdownRenderer.body(markdown, dir, TestHighlighters.lookup, fences = sessions)

        assertEquals(
            listOf("language-fake", "language-kotlin", "language-nothing"),
            body.select("pre > code").map { it.className() },
        )
        assertEquals(listOf("skip\n", "val x = 1\n", "val y\n"), body.select("pre > code").map { it.wholeText() })
        assertEquals(listOf("val"), body.select("code.language-kotlin span.keyword").map { it.text() })
        assertTrue(body.select("code.language-nothing span").isEmpty())
        assertEquals(emptyList(), fake.sessions.single().blocks)
    }

    @Test
    fun `a placeholder stands on lines of its own, as fenced code does`() {
        val body =
            MarkdownRenderer.body(
                "- item\n  ```fake\n  A\n  ```\n",
                dir,
                TestHighlighters.lookup,
                fences = sessions,
            )

        assertEquals("item\n<div class=\"fake\">A\n</div>\n", body.selectFirst("li")?.html())
    }

    @Test
    fun `each view's preview has its own sessions, which render it again and close with it`() {
        val viewer = MarkdownFileViewer(TestHighlighters.registry, fake.registry())
        val preview = viewer.newPreview()
        val session = fake.sessions.last()
        var rerenders = 0
        preview.attach({ rerenders++ }) { null }

        session.rerender()
        viewer.newPreview()

        assertEquals(1, rerenders)
        assertEquals(3, fake.sessions.size, "the viewer's, and one per view")
        assertFalse(session.closed)
        preview.detach()
        assertTrue(session.closed)
    }
}
