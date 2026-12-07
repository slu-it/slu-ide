package dev.sluide.editors.markdown.editing.links

import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.checks.anchorsOf
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The anchors are checked against the ids of the real preview renderer, not against slugs written by hand. */
class HeadingAnchorsTest {
    @TempDir
    lateinit var dir: Path

    private fun renderedIds(markdown: String): List<String> =
        MarkdownRenderer
            .body(markdown, Path.of("/w"), { null }, frontMatter = true)
            .select("h1, h2, h3, h4, h5, h6")
            .map { it.id() }

    private fun check(markdown: String) {
        val ids = renderedIds(markdown)
        assertTrue(ids.isNotEmpty(), "the sample has headings")
        assertEquals(ids, headingAnchors(markdown).map { it.id }, markdown)
    }

    @Test
    fun `duplicates get the suffix the renderer gives them`() {
        check("# Same\n\n## Same\n\n## Same\n\n# same\n")
    }

    @Test
    fun `punctuation, markup, code, unicode and numbers`() {
        check(
            "# Hello, World!\n\n## `code` and *em* and [link](x)\n\n## Ünï Cödé 日本語\n\n## 3. Step (one)\n\n### a_b-c\n",
        )
    }

    @Test
    fun `setext headings, quotes, lists, front matter and fenced lines`() {
        check(
            "---\ntitle: x\n# not: heading\n---\n\nTitle\n=====\n\n> ## Quoted\n\n- ## In list\n\n```\n# not a heading\n```\n\n## After\n",
        )
    }

    @Test
    fun `inline math in a heading`() {
        check("# Energy \$E=mc^2\$ here\n\n## Next\n")
    }

    @Test
    fun `the completion and the broken-anchor check get the same ids for a tricky document`() {
        val deep = "> - ".repeat(60) + "## Deep *one*"
        val markdown =
            "# Same\n\n## Same\n\n## `Same`\n\n## Ünï *Cödé* 日本\n\n## a_b `x` **y**\n\n$deep\n\n# Same\n"
        val ids = headingAnchors(markdown).map { it.id }
        assertEquals(renderedIds(markdown), ids)
        assertEquals(ids.toSet(), anchorsOf(MarkdownRenderer.parse(markdown, frontMatter = true)))
    }

    @Test
    fun `levels and texts come from the headings`() {
        val anchors = headingAnchors("# One\n\n### Three `x`\n")
        assertEquals(listOf(1, 3), anchors.map { it.level })
        assertEquals(listOf("One", "Three x"), anchors.map { it.text })
    }

    @Test
    fun `no headings, no anchors`() {
        assertEquals(emptyList(), headingAnchors("just text\n"))
        assertEquals(emptyList(), headingAnchors(""))
    }

    @Test
    fun `the text drops markup, keeps math's tex and joins the lines of a setext heading`() {
        assertEquals("Energy E=mc^2", headingAnchors("# Energy \$E=mc^2\$\n").single().text)
        assertEquals("old new", headingAnchors("# ~~old~~ new\n").single().text)
        assertEquals("Line one line two", headingAnchors("Line one\nline two\n===\n").single().text)
        assertEquals("a b", headingAnchors("a\\\nb\n===\n").single().text)
    }

    @Test
    fun `an underscore belongs to the word the popup filters by`() {
        assertEquals(listOf("x"), anchorCompletions(headingAnchors("# X\n"), "a_b").map { it.label })
    }

    @Test
    fun `an unreadable Markdown file has no anchors`() {
        val file = Files.writeString(dir.resolve("locked.md"), "# A\n")
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"))
        } catch (e: UnsupportedOperationException) {
            assumeTrue(false, "no POSIX permissions: $e")
        }
        assumeTrue(!Files.isReadable(file), "the file stays readable (running as root)")
        assertEquals(emptyList(), anchorsOfFile(file))
    }

    @Test
    fun `an empty heading has the id the renderer gives it`() {
        val ids = headingAnchors("#\n\n## A\n").map { it.id }
        assertEquals(2, ids.size)
        assertEquals("a", ids.last())
        assertEquals(renderedIds("#\n\n## A\n"), ids)
    }

    @Test
    fun `a path without a file name has no anchors`() {
        assertEquals(emptyList(), anchorsOfFile(Path.of("/")))
    }

    @Test
    fun `a named pipe is not read, which would block forever`() {
        val pipe = dir.resolve("pipe.md")
        val made =
            try {
                ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0
            } catch (e: java.io.IOException) {
                false
            }
        assumeTrue(made, "no mkfifo here")
        assertTimeoutPreemptively(Duration.ofSeconds(10)) { assertEquals(emptyList(), anchorsOfFile(pipe)) }
    }
}
