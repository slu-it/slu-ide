package dev.sluide.editors.markupediting

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.test.assertEquals

/** [listFolder]: which entries of a folder are offered for a typed path, and in which order. */
class FolderListingTest {
    @TempDir
    lateinit var root: Path

    private fun file(relative: String): Path {
        val path = root.resolve(relative)
        Files.createDirectories(path.parent)
        return Files.writeString(path, "x")
    }

    private fun names(
        prefix: String = "",
        accept: (String) -> Boolean = { true },
    ) = listFolder(root, prefix, accept).map { it.name }

    @Test
    fun `folders come first, then files, each sorted, hidden ones left out`() {
        file("b.md")
        file("A.md")
        file("zeta/x.md")
        file("alpha/x.md")
        file(".secret")
        file(".git/config")
        assertEquals(
            listOf(
                FolderEntry("alpha", true),
                FolderEntry("zeta", true),
                FolderEntry("A.md", false),
                FolderEntry("b.md", false),
            ),
            listFolder(root, ""),
        )
    }

    @Test
    fun `only names that start with the prefix are listed, ignoring case`() {
        file("my-notes.md")
        file("My-other.md")
        file("Readme.md")
        assertEquals(listOf("my-notes.md", "My-other.md"), names("my-"))
        assertEquals(listOf("Readme.md"), names("rEA"))
    }

    @Test
    fun `names the accept function refuses are left out`() {
        file("plain.md")
        file("my notes.md")
        assertEquals(listOf("plain.md"), names { ' ' !in it })
        assertEquals(listOf("my notes.md", "plain.md"), names())
    }

    @Test
    fun `at most 500 entries are listed, the first ones by name`() {
        repeat(MAX_PATH_ITEMS + 1) { Files.createFile(root.resolve("f%03d.md".format(it))) }
        val names = names()
        assertEquals(500, names.size)
        assertEquals("f000.md", names.first())
        assertEquals("f499.md", names.last())
    }

    @Test
    fun `a missing folder or a file as folder gives no entries`() {
        val file = file("a.md")
        assertEquals(emptyList(), listFolder(root.resolve("nope"), ""))
        assertEquals(emptyList(), listFolder(file, ""))
    }

    @Test
    fun `a name with a line break is never listed`() {
        file("ok.md")
        file("a\nb.md")
        assertEquals(listOf("ok.md"), names())
    }

    @Test
    fun `a name with a carriage return is not listed`() {
        file("ok.md")
        try {
            file("a\rb.md")
        } catch (e: InvalidPathException) {
            assumeTrue(false, "the file system refuses the name: $e")
        }
        assertEquals(listOf("ok.md"), names())
    }

    @Test
    fun `names that differ only in case sort upper case first`() {
        file("b.md")
        file("B.md")
        assumeTrue(Files.list(root).use { it.count() } == 2L, "a case-insensitive file system")
        assertEquals(listOf("B.md", "b.md"), names())
    }

    @Test
    fun `names are sorted ignoring case before the exact name`() {
        file("a.md")
        file("B.md")
        assertEquals(listOf("a.md", "B.md"), names())
    }
}
