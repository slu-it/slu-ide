package dev.sluide.rustcommon

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.setPosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CargoCoverageTest {
    @TempDir
    lateinit var project: Path

    @Test
    fun `the project folder and ordinary folders below it are covered`() {
        project.resolve("a/b").createDirectories()

        assertTrue(CargoCoverage.covers(project, project))
        assertTrue(CargoCoverage.covers(project.resolve("a"), project))
        assertTrue(CargoCoverage.covers(project.resolve("a/b"), project))
        assertTrue(CargoCoverage.covers(project.resolve("not/created/yet"), project))
    }

    @ParameterizedTest
    @ValueSource(strings = [".hidden", "target", "node_modules", "build", "out"])
    fun `a folder in or below a skipped folder is not covered`(skipped: String) {
        project.resolve("$skipped/pkg/deeper").createDirectories()

        assertFalse(CargoCoverage.covers(project.resolve(skipped), project))
        assertFalse(CargoCoverage.covers(project.resolve("$skipped/pkg"), project))
        assertFalse(CargoCoverage.covers(project.resolve("ok/$skipped/pkg/deeper"), project))
    }

    @Test
    fun `names that only look like skipped folders are covered`() {
        assertTrue(CargoCoverage.covers(project.resolve("targets"), project))
        assertTrue(CargoCoverage.covers(project.resolve("my.build"), project))
        assertTrue(CargoCoverage.covers(project.resolve("output"), project))
    }

    @Test
    fun `a folder below a symlinked folder is not covered, nor the link itself`() {
        val real = project.resolve("real/pkg").createDirectories().parent
        Files.createSymbolicLink(project.resolve("linked"), real)
        Files.createDirectories(project.resolve("a"))
        Files.createSymbolicLink(project.resolve("a/linked2"), real)

        assertFalse(CargoCoverage.covers(project.resolve("linked"), project))
        assertFalse(CargoCoverage.covers(project.resolve("linked/pkg"), project))
        assertFalse(CargoCoverage.covers(project.resolve("a/linked2/pkg"), project))
        assertTrue(CargoCoverage.covers(project.resolve("real/pkg"), project))
    }

    @Test
    fun `eight levels down are covered and nine are not`() {
        assertTrue(CargoCoverage.covers(project.resolve("a/b/c/d/e/f/g/h"), project))
        assertFalse(CargoCoverage.covers(project.resolve("a/b/c/d/e/f/g/h/i"), project))
    }

    @Test
    fun `a folder outside the project is not covered, and paths are normalized first`() {
        assertFalse(CargoCoverage.covers(project.parent, project))
        assertFalse(CargoCoverage.covers(project.resolve("../elsewhere"), project))
        assertTrue(CargoCoverage.covers(project.resolve("a/../b"), project.resolve("./")))
    }

    @Test
    fun `the project folder itself may be below a hidden or linked folder`() {
        val hidden = project.resolve(".work/target/proj").createDirectories()
        project.resolve("l").let { Files.createSymbolicLink(it, hidden.parent) }

        assertTrue(CargoCoverage.covers(hidden, hidden))
        assertTrue(CargoCoverage.covers(hidden.resolve("x"), hidden))
        assertTrue(CargoCoverage.covers(project.resolve("l/proj/x"), project.resolve("l/proj")))
    }

    @Test
    fun `a project folder that is itself a symlink is covered`() {
        val real = project.resolve("real/pkg").createDirectories()
        val link = Files.createSymbolicLink(project.resolve("link"), real)

        assertTrue(CargoCoverage.covers(link, link))
    }

    @Test
    fun `an unreadable project folder or level covers nothing, and a missing one is not unreadable`() {
        val locked = project.resolve("locked/pkg").createDirectories().parent
        locked.setPosixFilePermissions(PosixFilePermissions.fromString("-wx------"))
        try {
            assumeFalse(Files.isReadable(locked), "runs as a user that reads everything")

            assertFalse(CargoCoverage.covers(locked, locked))
            assertFalse(CargoCoverage.covers(locked.resolve("pkg"), locked))
            assertFalse(CargoCoverage.covers(locked, project))
            assertTrue(CargoCoverage.covers(project, project))
        } finally {
            locked.setPosixFilePermissions(PosixFilePermissions.fromString("rwx------"))
        }
    }
}
