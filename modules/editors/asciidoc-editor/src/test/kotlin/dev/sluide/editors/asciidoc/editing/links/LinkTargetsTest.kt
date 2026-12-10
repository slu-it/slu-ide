package dev.sluide.editors.asciidoc.editing.links

import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.preview.AsciidocPreview
import dev.sluide.editors.preview.FakeFenceRenderer
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The small rules the link completion and the link checks share. */
class LinkTargetsTest {
    @Test
    fun `the root is the project folder for a file inside it, else the file's folder`() {
        val project = Path.of("/work/project")

        assertEquals(project, previewRoot(Path.of("/work/project/docs/a.adoc"), project))
        assertEquals(Path.of("/work/other"), previewRoot(Path.of("/work/other/a.adoc"), project))
        assertEquals(Path.of("/work/other"), previewRoot(Path.of("/work/other/a.adoc"), null))
        assertEquals(
            Path.of("/work/projectx"),
            previewRoot(Path.of("/work/projectx/a.adoc"), project),
            "no prefix match",
        )
        assertEquals(Path.of("/"), previewRoot(Path.of("/"), null), "the file system root has no folder")
    }

    @Test
    fun `a target is decoded as the preview reads it, a plus stays and a broken escape is kept`() {
        assertEquals("my notes[1].adoc", decodedTarget("my%20notes%5B1].adoc"))
        assertEquals("a+b.adoc", decodedTarget("a+b.adoc"))
        assertEquals("100%.adoc", decodedTarget("100%.adoc"))
        assertEquals("grüße", decodedTarget("gr%C3%BC%C3%9Fe"))
    }

    @Test
    fun `AsciiDoc names are those with an AsciiDoc extension`() {
        assertTrue(isAsciidocName("a.adoc"))
        assertTrue(isAsciidocName("a.asciidoc"))
        assertFalse(isAsciidocName("a.txt"))
        assertFalse(isAsciidocName("adoc"))
        assertFalse(isAsciidocName(null))
    }

    @Test
    fun `a delimited block hides its lines and a comment line is hidden`() {
        val lines = "a\n----\nb\n....\n----\nc\n// d\n".split('\n')

        assertEquals(listOf(false, true, true, true, true, false, true, false), opaqueLines(lines).toList())
    }

    @Test
    fun `a fence of three backticks and an info string hides its lines, four backticks are no fence`() {
        val lines = "a\n```yaml\nb\n```\nc\n````\nd".split('\n')

        assertEquals(listOf(false, true, true, true, false, false, false), opaqueLines(lines).toList())
    }

    @Test
    fun `the root is the one the preview computes for the same file and project folder`() {
        val preview =
            AsciidocPreview(
                FakeAsciidocConversions(),
                FakeFenceRenderer().registry(),
                { null },
                { _, _ -> AutoCloseable {} },
                Runnable::run,
            )
        val project = Path.of("/work/project")
        val cases =
            listOf(
                Path.of("/work/project/docs/a.adoc") to project,
                Path.of("/work/project/a.adoc") to project,
                Path.of("/work/other/a.adoc") to project,
                Path.of("/work/projectx/a.adoc") to project,
                Path.of("/work/other/a.adoc") to null,
            )

        for ((file, folder) in cases) {
            assertEquals(preview.root(file, folder), previewRoot(file, folder), "$file in $folder")
        }
    }
}
