package dev.sluide.editors.markdown.checks

import dev.sluide.editors.intelligence.SourceSeverity
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.assertEquals

/** The `#anchor` checks of [MarkdownLinkDiagnostics], in this file and in another Markdown file. */
class MarkdownAnchorDiagnosticsTest {
    @TempDir
    lateinit var root: Path

    private val folder get() = root.resolve("docs").createDirectories()

    private fun report(text: String): List<String> =
        MarkdownLinkDiagnostics({ root }).analyze(folder.resolve("doc.md"), text) { false }.map {
            assertEquals(SourceSeverity.WARNING, it.severity)
            "${it.message} @ ${text.substring(it.start, it.end)}"
        }

    @Test
    fun `an anchor that matches a heading of the file is fine, a missing one is a warning`() {
        assertEquals(emptyList(), report("# Getting Started\n\n[a](#getting-started)"))
        assertEquals(
            listOf("No heading #nope in this file @ #nope"),
            report("# Getting Started\n\n[a](#nope)"),
        )
    }

    @Test
    fun `the ids are the preview's, with duplicate suffixes, markup in headings and non-ASCII`() {
        val text = "# Intro\n\n## Intro\n\n## Intro\n\n## **Bold** and `code`\n\n## Ärger über Öl\n"
        // The expected ids are what HeadingAnchorExtension makes of these headings.
        assertEquals(
            emptyList(),
            report("$text\n[a](#intro) [b](#intro-1) [c](#intro-2) [d](#bold-and-code) [e](#ärger-über-öl)"),
        )
        assertEquals(listOf("No heading #intro-3 in this file @ #intro-3"), report("$text\n[a](#intro-3)"))
    }

    @Test
    fun `an anchor is case-sensitive`() {
        assertEquals(listOf("No heading #Intro in this file @ #Intro"), report("# Intro\n[a](#Intro)"))
    }

    @Test
    fun `a heading in fenced code is none, one in a quote or a list is`() {
        assertEquals(
            listOf("No heading #fake in this file @ #fake"),
            report("```\n# Fake\n```\n[a](#fake)"),
        )
        assertEquals(emptyList(), report("> # Quoted\n\n- # Listed\n\n[a](#quoted) [b](#listed)"))
    }

    @Test
    fun `an HTML id or the name of an anchor tag is an anchor, in blocks and inline`() {
        val text =
            "<div id=\"block-id\">x</div>\n\n<a name=\"old-style\"></a>\n\ntext <span id='inline-id'>x</span> <a name=\"inline-name\">y</a>\n\n"
        assertEquals(
            emptyList(),
            report("$text[a](#block-id) [b](#old-style) [c](#inline-id) [d](#inline-name) [e](#top)"),
        )
        // Only an id counts on any element; a name only on an anchor tag.
        assertEquals(1, report("<p name=\"p-name\">x</p>\n\n[b](#p-name)").size)
    }

    @Test
    fun `an empty fragment and top are the page's start`() {
        assertEquals(emptyList(), report("[a](#) [b](#top)"))
    }

    @Test
    fun `an anchor in a definition is checked as one in a link`() {
        assertEquals(listOf("No heading #nope in this file @ #nope"), report("[r]: #nope\n"))
    }

    @Test
    fun `an anchor into another Markdown file is checked in that file, present or missing`() {
        folder.resolve("other.md").writeText("# Other Heading\n\n## Same\n\n## Same\n")
        assertEquals(
            emptyList(),
            report("[a](other.md#other-heading) [b](other.md#same-1) [c](./other.md?x=1#same)"),
        )
        assertEquals(
            listOf("No heading #gone in other.md @ #gone"),
            report("[a](other.md#gone)"),
        )
    }

    @Test
    fun `the underline starts at the hash of the link, not at an earlier one`() {
        folder.resolve("other.md").writeText("# Other\n")
        assertEquals(
            listOf("No heading #gone in other.md @ #gone"),
            report("# Head\n\n[a](other.md#gone) #later"),
        )
    }

    @Test
    fun `a hash written as an entity is searched for in the destination only`() {
        // The destination is decoded to #nope, but the only # written in it is the entity's: no later # is taken.
        assertEquals(listOf("No heading #nope in this file @ #35;nope"), report("[a](&#35;nope) text # more"))
    }

    @Test
    fun `an anchor into this very file by its name is checked against the text, not the disk`() {
        folder.resolve("doc.md").writeText("# Old\n")
        assertEquals(emptyList(), report("# New\n[a](doc.md#new)"))
        assertEquals(listOf("No heading #old in this file @ #old"), report("# New\n[a](doc.md#old)"))
    }

    @Test
    fun `a missing other file is the file warning only, not an anchor one`() {
        assertEquals(
            listOf("Link target not found: gone.md @ gone.md#x"),
            report("[a](gone.md#x)"),
        )
    }

    @Test
    fun `an anchor into a file that is no Markdown, a folder or an oversized file is not checked`() {
        folder.resolve("data.txt").writeText("# Heading\n")
        folder.resolve("sub").createDirectories()
        folder.resolve("big.md").writeBytes(ByteArray((1 shl 20) + 1) { 'a'.code.toByte() })
        folder.resolve("binary.md").writeBytes(byteArrayOf(0xC3.toByte(), 0x28, 0xFF.toByte()))
        assertEquals(emptyList(), report("[a](data.txt#nope) [b](sub#nope) [c](big.md#nope) [d](binary.md#nope)"))
        assertEquals(emptyList(), report("[e](file:///#nope)"), "the file system root has no file name")
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a named pipe that looks like a Markdown file is never opened, which would block for ever`() {
        val pipe = folder.resolve("pipe.md")
        // Where mkfifo is missing (Windows) the test cannot run.
        val made = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(made, "mkfifo is not available")

        assertEquals(emptyList(), report("[a](pipe.md#nope)"))
    }

    @Test
    fun `a file of exactly one mebibyte is read`() {
        val head = "# Hi\n"
        folder.resolve("edge.md").writeBytes((head + "a".repeat((1 shl 20) - head.length)).toByteArray())
        assertEquals(emptyList(), report("[a](edge.md#hi)"))
        assertEquals(listOf("No heading #no in edge.md @ #no"), report("[a](edge.md#no)"))
    }

    @Test
    fun `an anchor into another file counts its HTML ids and its front matter is no heading`() {
        folder.resolve("other.md").writeText("---\ntitle: # not a heading\n---\n<a id=\"x\"></a>\n")
        assertEquals(emptyList(), report("[a](other.md#x)"))
        assertEquals(
            listOf("No heading #not-a-heading in other.md @ #not-a-heading"),
            report("[a](other.md#not-a-heading)"),
        )
    }

    @Test
    fun `an uppercase extension is a Markdown file too`() {
        folder.resolve("OTHER.MARKDOWN").writeText("# A\n")
        assertEquals(listOf("No heading #b in OTHER.MARKDOWN @ #b"), report("[a](OTHER.MARKDOWN#b)"))
        folder.resolve("page.mdx").writeText("# A\n")
        assertEquals(listOf("No heading #b in page.mdx @ #b"), report("[a](page.mdx#b)"))
    }

    @Test
    fun `an anchor of HTML inside a heading counts, the heading's own id too`() {
        assertEquals(emptyList(), report("# Title <a name=\"in-heading\"></a>\n\n[a](#in-heading) [b](#title)"))
    }
}
