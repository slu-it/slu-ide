package dev.sluide.editors.markdown

import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.LiveUpdate
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MarkdownFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private val viewer = MarkdownFileViewer(TestHighlighters.registry, TestFences.registry)

    private fun file(name: String) = dir.resolve(name).apply { writeText("# Title\n") }

    @Test
    fun `opens Markdown text files only`() {
        val names = listOf("README.md", "notes.markdown", "LEGACY.MD", "docs.mdx", "notes.txt", "md")
        assertEquals(listOf("README.md", "notes.markdown", "LEGACY.MD"), names.filter { viewer.canOpen(file(it)) })
        assertFalse(viewer.canOpen(dir.resolve("missing.md")))
        assertFalse(viewer.canOpen(dir.resolve("binary.md").apply { writeBytes(byteArrayOf(0x61, 0x00)) }))
    }

    @Test
    fun `is chosen for Markdown files, before the default text viewer`() {
        val fallback = DefaultTextFileViewer()
        val viewers = FileViewers(listOf(fallback, viewer), fallback)

        assertSame(viewer, viewers.viewerFor(file("README.md")))
    }

    @Test
    fun `each view's preview highlights fenced code through the registry`() {
        val preview = viewer.newPreview() as MarkdownPreview

        val page = preview.page("```kotlin\nval x = 1\n```\n", dir, dark = false)

        assertTrue("""<span class="keyword">val</span>""" in page, page)
    }

    @Test
    fun `diffs are highlighted like the source`() {
        val spans = viewer.sourceHighlighter.highlight("# Title\n")
        assertEquals(TokenStyle.KEYWORD, spans.single { it.start <= 1 && 1 < it.end }.style)
    }

    @Test
    fun `the HTML export draws fences with the viewer's renderers`() {
        val fake = FakeFenceRenderer()
        val preview = MarkdownFileViewer(TestHighlighters.registry, fake.registry()).newPreview()
        val export = preview.exports.single() as MarkdownHtmlExport

        val page = export.render(dir.resolve("notes.md"), "```fake\nA -> B\n```\n")

        assertEquals(listOf("A -> B\n"), fake.sessions.flatMap { it.blocks }.map { it.code })
        assertEquals(listOf("fake problem"), page.problems)
    }

    @Test
    fun `its preview has an HTML export`() {
        assertEquals(listOf("HTML"), viewer.newPreview().exports.map { it.label })
    }

    /** [block] on a thread of its own, as the view's build thread runs it. */
    private fun <T> offFx(block: () -> T): T {
        val thread = Executors.newSingleThreadExecutor()
        try {
            return CompletableFuture.supplyAsync(block, thread).get()
        } finally {
            thread.shutdown()
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "# Title\n\nText with `code`.\n",
            "Inline \$a^2\$ and\n\n\$\$\n\\frac{1}{2}\n\$\$\n",
            "Before\n\n```diagram\ngraph LR\n  A --> B\n```\n",
            "Before\n\n```fake\nA -> B\n```\n",
        ],
    )
    fun `a page built off the FX thread is the page the preview shows`(markdown: String) {
        val fences = FenceRenderers(listOf(AssetFenceRenderer(), FakeFenceRenderer()))
        val viewer = MarkdownFileViewer(TestHighlighters.registry, fences)
        val shown = (viewer.newPreview() as MarkdownPreview).page(markdown, dir, dark = true)

        val built = offFx { viewer.newPreview().build(markdown, dir.resolve("notes.md"), true, dir, null) }

        assertEquals(shown, built.html)
        // The page's body is the content, then the page's scripts.
        val content = Jsoup.parseBodyFragment(built.body).body().html()
        assertTrue(
            content.isNotBlank() &&
                Jsoup
                    .parse(shown)
                    .body()
                    .html()
                    .startsWith(content),
            built.body,
        )
        assertNull(built.problem, "Markdown has no invalid text")
    }

    @Test
    fun `pages with the same assets have the same frame, the first formula or diagram changes it`() {
        val preview = MarkdownFileViewer(TestHighlighters.registry, AssetFences.registry).newPreview()
        val file = dir.resolve("notes.md")

        fun frame(
            markdown: String,
            dark: Boolean = false,
        ) = preview.build(markdown, file, dark, dir, null).frame

        assertEquals(frame("One\n"), frame("# Two\n\nmore\n"))
        assertEquals(frame("\$a\$\n"), frame("Text \$b\$\n"))
        assertNotEquals(frame("One\n"), frame("One \$a\$\n"))
        assertNotEquals(frame("One\n"), frame("One\n\n```diagram\nA\n```\n"))
        assertEquals(frame("One\n"), frame("Two\n", dark = true), "dark is no part of it")
    }

    @Test
    fun `the preview declares that it maximizes figures`() {
        assertTrue(viewer.newPreview().maximizesFigures)
    }

    @Test
    fun `the preview updates in place, at Markdown's cost`() {
        val preview = viewer.newPreview()

        assertEquals(LiveUpdate.MORPH, preview.liveUpdate)
        assertEquals(25.0 + 0.6 * 10, preview.liveCost.millis(10_000))
    }
}
