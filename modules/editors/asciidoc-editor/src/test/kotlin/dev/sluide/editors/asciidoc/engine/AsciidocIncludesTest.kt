package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val MAX_FILE = 5L shl 20

class AsciidocIncludesTest {
    @TempDir
    lateinit var dir: Path

    private val engine by lazy { startedEngine() }

    private lateinit var root: Path
    private lateinit var secret: Path

    @BeforeEach
    fun files() {
        root = dir.resolve("root").createDirectories()
        secret = dir.resolve("outside/secret.adoc")
        secret.parent.createDirectories()
        secret.writeText("SECRET content\n")
    }

    private fun main(target: String) = "= Doc\n\nBefore.\n\ninclude::$target[]\n\nAfter.\n"

    private fun convert(text: String) = engine.convert(text, root.resolve("main.adoc"), root)

    /** The include on line 4 of [main] was refused with [message], and nothing of the outside file was read. */
    private fun assertRefused(
        result: AsciidocResult,
        message: String,
    ) {
        assertEquals(listOf(AsciidocProblem(4, SourceSeverity.ERROR, message)), result.problems)
        assertTrue("Unresolved directive in main.adoc - include::" in result.body, result.body)
        assertFalse("SECRET" in result.body, result.body)
        assertTrue("After." in result.body, result.body)
    }

    @ParameterizedTest
    @ValueSource(strings = ["../outside/secret.adoc", "../outside/nowhere.adoc"])
    fun `a relative path out of the root is refused, whether the file exists or not`(target: String) {
        assertRefused(convert(main(target)), "Include outside the project: $target")
    }

    @Test
    fun `an attribute that expands to a path out of the root is refused`() {
        val result = convert(":attr: ../outside/secret.adoc\n\ninclude::{attr}[]\n")

        assertEquals(
            listOf(AsciidocProblem(2, SourceSeverity.ERROR, "Include outside the project: ../outside/secret.adoc")),
            result.problems,
        )
        assertFalse("SECRET" in result.body, result.body)
    }

    @Test
    fun `a stylesheet set in an included file is reported`() {
        root.resolve("attrs.adoc").writeText(":stylesheet: inc.css\n:stylesdir: styles\n")

        val result = convert("= Doc\n\ninclude::attrs.adoc[]\n\ntext\n")

        assertEquals("inc.css", result.stylesheet)
        assertEquals("styles", result.stylesdir)
    }

    @Test
    fun `an absolute path out of the root is refused`() {
        assertRefused(convert(main(secret.toString())), "Include outside the project: $secret")
    }

    @Test
    fun `a link inside the root to a file outside is refused`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "symbolic links need rights on Windows")
        Files.createSymbolicLink(root.resolve("link.adoc"), secret)

        assertRefused(convert(main("link.adoc")), "Include outside the project: link.adoc")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://example.org/x.adoc",
            "HTTP://example.org/x.adoc",
            "file:///etc/passwd",
            "ftp://example.org/x.adoc",
            "data:text/plain,hello",
        ],
    )
    fun `a URL is not read`(url: String) {
        assertRefused(convert(main(url)), "URL includes are not read: $url")
    }

    @ParameterizedTest
    @ValueSource(strings = ["nope.adoc", "folder", "a\u0000b.adoc"])
    fun `a missing file, a folder and an impossible path are not found`(target: String) {
        root.resolve("folder").createDirectories()

        assertRefused(convert(main(target)), "Include not found: $target")
    }

    @Test
    fun `missing files the includes name inside the root are listed, those outside not`() {
        val result = convert("include::sub/later.adoc[]\n\ninclude::../outside/nowhere.adoc[]\n")

        assertEquals(setOf(root.toRealPath().resolve("sub/later.adoc")), result.included)
    }

    @ParameterizedTest
    @ValueSource(longs = [MAX_FILE + 1, 1L shl 30])
    fun `a file over 5 MiB is refused without reading it whole`(size: Long) {
        // Written as a sparse file: the gigabyte costs no disk, and reading it whole would not fit the heap.
        RandomAccessFile(root.resolve("big.adoc").toFile(), "rw").use { it.setLength(size) }

        assertRefused(convert(main("big.adoc")), "Include too large: big.adoc")
    }

    @Test
    fun `includes past 16 MiB in total are refused, up to it they are read`() {
        // Whole lines, so that lines=1 hands Asciidoctor one short line of each.
        fun lines(bytes: Long) = "x".repeat(1023).plus("\n").repeat((bytes / 1024).toInt())
        root.resolve("five.adoc").writeText(lines(MAX_FILE))
        root.resolve("one.adoc").writeText(lines(1L shl 20))
        root.resolve("tiny.adoc").writeText("t\n")
        val text =
            List(3) { "include::five.adoc[lines=1]" }
                .plus(listOf("include::one.adoc[lines=1]", "include::tiny.adoc[]"))
                .joinToString("\n\n")

        val result = convert(text)

        assertEquals(
            listOf(AsciidocProblem(8, SourceSeverity.ERROR, "Includes too large in total: tiny.adoc")),
            result.problems,
        )
        val read = page(result).select("div.paragraph p").map { it.text() }.filter { it.startsWith("xxx") }
        assertEquals(4, read.size, result.body)
        assertTrue("Unresolved directive in main.adoc - include::tiny.adoc[]" in result.body, result.body)
    }

    @Test
    fun `a root that does not exist includes nothing`() {
        val gone = dir.resolve("gone")

        val result = engine.convert(main("x.adoc"), gone.resolve("main.adoc"), gone)

        assertRefused(result, "Include outside the project: x.adoc")
    }

    @Test
    fun `an xref to a file included from a folder links inside the page`() {
        root.resolve("sub").createDirectories()
        root.resolve("sub/part.adoc").writeText("== Part\n\n[[spot]]\nThe spot.\n")

        val result = convert("= Doc\n\ninclude::sub/part.adoc[]\n\nSee <<sub/part.adoc#spot,the spot>>.\n")

        assertEquals("#spot", page(result).selectFirst("a:containsOwn(the spot)")?.attr("href"), result.body)
    }

    @Test
    fun `a file including itself is refused`() {
        root.resolve("main.adoc").writeText(main("main.adoc"))

        assertRefused(convert(main("main.adoc")), "Include loop: main.adoc")
    }

    @Test
    fun `a loop through two files is refused where it closes`() {
        root.resolve("a.adoc").writeText("In a.\n\ninclude::b.adoc[]\n")
        root.resolve("b.adoc").writeText("In b.\n\ninclude::a.adoc[]\n")

        val result = convert(main("a.adoc"))

        assertEquals(listOf(AsciidocProblem(4, SourceSeverity.ERROR, "Include loop: a.adoc")), result.problems)
        assertTrue("In a." in result.body && "In b." in result.body, result.body)
        assertTrue("Unresolved directive in b.adoc - include::a.adoc[]" in result.body, result.body)
        assertEquals(setOf(root.resolve("a.adoc").toRealPath(), root.resolve("b.adoc").toRealPath()), result.included)
    }

    @Test
    fun `a chain deeper than 64 includes is cut there`() {
        for (level in 1..65) root.resolve("d$level.adoc").writeText("Level $level.\n\ninclude::d${level + 1}.adoc[]\n")

        val result = convert(main("d1.adoc"))

        assertEquals(
            listOf(AsciidocProblem(4, SourceSeverity.ERROR, "Include deeper than 64 levels: d65.adoc")),
            result.problems,
        )
        assertTrue("Level 64." in result.body && "Level 65." !in result.body, result.body)
        assertEquals(64, result.included.size)
    }

    @Test
    fun `a file that cannot be read is refused`() {
        assumeTrue(root.fileSystem.supportedFileAttributeViews().contains("posix"), "needs POSIX permissions")
        val locked = root.resolve("locked.adoc")
        locked.writeText("SECRET locked\n")
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"))

        assertRefused(convert(main("locked.adoc")), "Include not readable: locked.adoc")
    }

    @Test
    fun `includes beyond the thousandth are refused`() {
        root.resolve("x.adoc").writeText("x\n")
        val text = (1..1001).joinToString("\n\n") { "include::x.adoc[]" }

        val result = convert(text)

        assertEquals(
            listOf(AsciidocProblem(2000, SourceSeverity.ERROR, "More than 1000 includes: x.adoc")),
            result.problems,
        )
    }

    @Test
    fun `nested includes resolve against the including file and are listed as real paths`() {
        root.resolve("inc").createDirectories()
        root.resolve("inc/chapter.adoc").writeText("Chapter.\n\ninclude::nested.adoc[]\n")
        root.resolve("inc/nested.adoc").writeText("Nested.\n")

        val result = convert(main("inc/chapter.adoc"))

        assertEquals(emptyList(), result.problems)
        assertTrue("Chapter." in result.body && "Nested." in result.body, result.body)
        assertEquals(
            setOf(root.resolve("inc/chapter.adoc").toRealPath(), root.resolve("inc/nested.adoc").toRealPath()),
            result.included,
        )
    }

    @Test
    fun `a root reached through a link reads its nested includes`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "symbolic links need rights on Windows")
        val linked = Files.createSymbolicLink(dir.resolve("linked"), root)
        root.resolve("inc").createDirectories()
        root.resolve("inc/chapter.adoc").writeText("Chapter.\n\ninclude::nested.adoc[]\n")
        root.resolve("inc/nested.adoc").writeText("Nested.\n")

        val result = engine.convert(main("inc/chapter.adoc"), linked.resolve("main.adoc"), linked)

        assertEquals(emptyList(), result.problems)
        assertTrue("Nested." in result.body, result.body)
    }

    @Test
    fun `a missing file behind a link out of the root is not listed`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "symbolic links need rights on Windows")
        Files.createSymbolicLink(root.resolve("linkdir"), secret.parent)

        val result = convert(main("linkdir/nope.adoc"))

        assertEquals(emptySet(), result.included)
    }

    @Test
    fun `missing files named through a linked root are listed under its real path`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "symbolic links need rights on Windows")
        val linked = Files.createSymbolicLink(dir.resolve("linked"), root)
        val real = root.toRealPath()
        val text = "include::sub/later.adoc[]\n\ninclude::${real.resolve("also.adoc")}[]\n"

        val result = engine.convert(text, linked.resolve("main.adoc"), linked)

        assertEquals(setOf(real.resolve("sub/later.adoc"), real.resolve("also.adoc")), result.included)
    }

    @Test
    fun `lines, tags and leveloffset select and shift the included text`() {
        root.resolve("tagged.adoc").writeText("one\n// tag::a[]\ntwo\n// end::a[]\nthree\n")
        root.resolve("section.adoc").writeText("== Shifted\n")
        val text =
            """
            = Doc

            == Top

            include::tagged.adoc[tag=a]

            include::tagged.adoc[lines=5]

            include::section.adoc[leveloffset=+1]

            include::tagged.adoc[tags=a;nope]
            """.trimIndent()

        val result = convert(text)

        val paragraphs = page(result).select("div.paragraph p").map { it.text() }
        assertEquals(listOf("two", "three", "two"), paragraphs)
        assertEquals(1, page(result).select("h3:containsOwn(Shifted)").size, result.body)
        assertEquals(
            listOf(AsciidocProblem(10, SourceSeverity.WARNING, "Tag 'nope' not found in include: tagged.adoc")),
            result.problems,
        )
    }
}
