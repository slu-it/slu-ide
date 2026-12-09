package dev.sluide.editors.markupediting

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.FileSystems
import java.nio.file.Path
import kotlin.test.assertEquals

class PathsTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `a path goes down and up with slashes, and the folder itself is a dot`() {
        assertEquals("img/a b.png", relativePath(Path.of("/p/docs/img/a b.png"), Path.of("/p/docs")))
        assertEquals("../../x/y.png", relativePath(Path.of("/p/x/y.png"), Path.of("/p/docs/sub")))
        assertEquals(".", relativePath(Path.of("/p/docs"), Path.of("/p/docs")))
    }

    @Test
    fun `a target no relative path reaches is its absolute path with slashes, a root-less one its names`() {
        // Another Windows drive cannot be built on Linux; a zip file system's root is another root as well.
        FileSystems.newFileSystem(dir.resolve("a.zip"), mapOf("create" to "true")).use { zip ->
            assertEquals("/x/y.png", relativePath(zip.getPath("/x", "y.png"), Path.of("/p/docs")))
        }
        assertEquals("x/y.png", relativePath(Path.of("x", "y.png"), Path.of("/p/docs")))
    }
}
