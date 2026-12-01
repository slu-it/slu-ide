package dev.sluide.editors.markdown

import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.preview.FakeFenceRenderer
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
}
