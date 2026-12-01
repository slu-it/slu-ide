package dev.sluide.editors.jsonyaml.schema

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The copies Open Schema writes: the file names (hostile ones too), the atomic replacing, which files count. */
class SchemaCopiesTest {
    @TempDir
    lateinit var folder: Path

    @ParameterizedTest
    @CsvSource(
        "package.json, package.json.json",
        "GitHub Workflow, GitHub_Workflow.json",
        "Deployment (apps/v1), Deployment__apps_v1_.json",
        "../../etc/passwd, .._.._etc_passwd.json",
        "..\\..\\evil, .._.._evil.json",
        "a'b\"c<d>, a_b_c_d_.json",
        "äö ☃, ____.json",
    )
    fun `a name is made safe for a file name`(
        name: String,
        expected: String,
    ) {
        assertEquals(expected, schemaCopyName(name))
    }

    @Test
    fun `a name of 300 characters is cut to 80, an empty name gets a name`() {
        val long = "x".repeat(300)

        assertEquals("x".repeat(80) + ".json", schemaCopyName(long))
        assertEquals("schema.json", schemaCopyName(""))
        assertEquals("____.json", schemaCopyName("\u0000\n\t/"))
    }

    @Test
    fun `a hostile name stays inside the folder`() {
        val copies = SchemaCopies(folder)

        val path = copies.write("../../escape", "{}")

        assertEquals(folder.toAbsolutePath().normalize(), path.parent)
        assertEquals("{}", path.readText())
    }

    @Test
    fun `a copy is written whole, replaces an older copy of the name and leaves no temp file`() {
        val copies = SchemaCopies(folder.resolve("not/yet/there"))

        val first = copies.write("package.json", "{\"a\": 1}")
        val second = copies.write("package.json", "{\"b\": 2}")

        assertEquals(first, second)
        assertEquals("{\"b\": 2}", second.readText())
        assertEquals(listOf("package.json.json"), copies.folder.listDirectoryEntries().map { it.name })
    }

    @Test
    fun `a copy that is replaced keeps the permissions of the file`() {
        assumeTrue(Files.getFileStore(folder).supportsFileAttributeView("posix"), "POSIX permissions")
        val copies = SchemaCopies(folder)
        val path = copies.write("package.json", "{\"a\": 1}")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))

        copies.write("package.json", "{\"b\": 2}")

        assertEquals("{\"b\": 2}", path.readText())
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)))
    }

    @Test
    fun `a copy that cannot be written throws and leaves no temp file`() {
        val copies = SchemaCopies(folder)
        // A folder with a file in it where the copy belongs: the move over it fails.
        folder
            .resolve(schemaCopyName("package.json"))
            .createDirectories()
            .resolve("keep.txt")
            .let(Files::createFile)

        assertFailsWith<IOException> { copies.write("package.json", "{}") }

        assertEquals(listOf("package.json.json"), folder.listDirectoryEntries().map { it.name })
    }

    @Test
    fun `the copies are the files in the folder, named by the schema they were written for`() {
        val copies = SchemaCopies(folder)
        val path = copies.write("GitHub Workflow", "{}")

        assertTrue(copies.holds(path))
        assertTrue(copies.holds(folder.resolve("other.json")))
        assertFalse(copies.holds(folder.resolveSibling("elsewhere.json")))
        assertFalse(copies.holds(folder.resolve("..").resolve("x.json")))
        assertEquals("GitHub Workflow", copies.nameOf(path))
        assertEquals("other", copies.nameOf(folder.resolve("other.json")))
    }
}
