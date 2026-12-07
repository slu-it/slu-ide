package dev.sluide.editors.markdown.editing.images

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ExistingFolderTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `an existing folder is itself, a missing one is its nearest existing ancestor`() {
        val sub = Files.createDirectory(dir.resolve("sub"))
        assertEquals(sub.toFile(), existingFolder(sub))
        assertEquals(sub.toFile(), existingFolder(sub.resolve("a/b/c")))
        assertEquals(dir.toFile(), existingFolder(dir.resolve("missing")))
    }

    @Test
    fun `a file counts as missing, so its folder is used`() {
        val file = Files.writeString(dir.resolve("f.txt"), "x")
        assertEquals(dir.toFile(), existingFolder(file))
    }

    @Test
    fun `a relative path with nothing existing gives none`() {
        // A relative path ends at its empty parent chain: no folder to start in.
        assertEquals(null, existingFolder(Path.of("no-such-folder-here/x")))
        assertNotNull(existingFolder(dir))
    }
}
