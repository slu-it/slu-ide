package dev.sluide.editors.asciidoc

import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions.Companion.result
import dev.sluide.editors.asciidoc.preview.AsciidocPreview
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.syntaxHighlighters
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.textediting.CommentSyntax
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AsciidocFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private val highlighters = syntaxHighlighters("dev.sluide.editors.asciidoc.highlight")

    private val engine = FakeAsciidocConversions(onFxThread = { false })

    private val fences = FakeFenceRenderer()

    /** What the previews hand to the FX thread. */
    private val pending = mutableListOf<Runnable>()

    private val viewer =
        AsciidocFileViewer(highlighters, fences.registry(), engine, { _, _ -> AutoCloseable {} }, pending::add)

    private fun file(name: String) = dir.resolve(name).apply { writeText("= Title\n") }

    @Test
    fun `opens AsciiDoc text files only`() {
        val names = listOf("guide.adoc", "notes.asciidoc", "OLD.ADOC", "key.asc", "notes.txt", "adoc")

        assertEquals(listOf("guide.adoc", "notes.asciidoc", "OLD.ADOC"), names.filter { viewer.canOpen(file(it)) })
        assertFalse(viewer.canOpen(dir.resolve("missing.adoc")))
        assertFalse(viewer.canOpen(dir.resolve("binary.adoc").apply { writeBytes(byteArrayOf(0x61, 0x00)) }))
    }

    @Test
    fun `is chosen for AsciiDoc files, before the default text viewer`() {
        val fallback = DefaultTextFileViewer()

        assertSame(viewer, FileViewers(listOf(fallback, viewer), fallback).viewerFor(file("guide.adoc")))
    }

    @Test
    fun `shows the content of AsciiDoc names, as the inner name of an encrypted file`() {
        assertEquals(
            listOf("x.adoc", "x.ASCIIDOC"),
            listOf("x.adoc", "x.ASCIIDOC", "x.asc", "x.md").filter(viewer::opensContent),
        )
    }

    @Test
    fun `the source is highlighted as AsciiDoc and comments out lines with slashes`() {
        assertSame(highlighters.forLanguage("asciidoc"), viewer.sourceHighlighter)
        assertEquals(CommentSyntax.LINE_SLASHES, viewer.comment)
    }

    @Test
    fun `a registry without the module's AsciiDoc highlighter is refused at once`() {
        val error =
            assertFailsWith<IllegalStateException> {
                AsciidocFileViewer(syntaxHighlighters(), fences.registry(), engine, { _, _ -> AutoCloseable {} })
            }

        assertEquals("no AsciiDoc highlighter in the registry", error.message)
    }

    @Test
    fun `each view gets its own preview, which converts with the viewer's engine and highlights listings`() {
        val first = viewer.newPreview()
        assertNotSame(first, viewer.newPreview())
        engine.becomeReady()
        // The shape of a real conversion of [source,kotlin] (AsciidocPageTest has the probe).
        engine.answer = { _, _, _ ->
            result(
                """<div class="listingblock" data-line="1"><div class="content"><pre class="highlight">""" +
                    """<code class="language-kotlin" data-lang="kotlin">val x = 1</code></pre></div></div>""",
            )
        }

        val page = (first as AsciidocPreview).build("text", dir.resolve("doc.adoc"), false, dir, null)

        assertEquals(1, engine.calls.size)
        assertEquals(1, pending.size, "the included folders go to the FX thread")
        assertTrue("""<span class="keyword">val</span>""" in page.html, page.html)
        assertEquals(0, engine.starts, "only an attached view starts the engine")
    }
}
