package dev.sluide.jsonschema.match

import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** Schemas on disk that a document names by a relative path. */
class LocalSchemasTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `a relative path is read from the folder of the document and made absolute and clean`() {
        Files.createDirectories(dir.resolve("a/b"))
        Files.writeString(dir.resolve("a/s.json"), "{}")
        val document = dir.resolve("a/b/doc.json")

        val ref = LocalSchemas.refFor(document, "../s.json", dir)

        assertEquals(
            SchemaRef("file:${dir.resolve("a/s.json").toRealPath()}", "s.json", null, SchemaOrigin.LOCAL_FILE),
            ref,
        )
    }

    @Test
    fun `the project is the limit, or the folder of the document without one`() {
        Files.createDirectories(dir.resolve("p/sub"))
        Files.writeString(dir.resolve("p/s.json"), "{}")
        Files.writeString(dir.resolve("p/sub/t.json"), "{}")
        Files.writeString(dir.resolve("out.json"), "{}")
        val document = dir.resolve("p/sub/doc.json")

        assertEquals("s.json", LocalSchemas.refFor(document, "../s.json", dir.resolve("p"))?.name)
        assertNull(LocalSchemas.refFor(document, "../s.json", null))
        assertEquals("t.json", LocalSchemas.refFor(document, "t.json", null)?.name)
        assertNull(LocalSchemas.refFor(document, "../../out.json", dir.resolve("p")))
        assertEquals("out.json", LocalSchemas.refFor(document, "../../out.json", dir)?.name)
    }

    @Test
    fun `a limit that is a folder with a name that only starts alike does not let a file through`() {
        Files.createDirectories(dir.resolve("proj"))
        Files.createDirectories(dir.resolve("proj-other"))
        Files.writeString(dir.resolve("proj-other/s.json"), "{}")

        assertNull(LocalSchemas.refFor(dir.resolve("proj/doc.json"), "../proj-other/s.json", dir.resolve("proj")))
    }

    @Test
    fun `a limit that does not exist lets nothing through`() {
        Files.writeString(dir.resolve("s.json"), "{}")
        assertNull(LocalSchemas.refFor(dir.resolve("doc.json"), "s.json", dir.resolve("missing-project")))
    }

    @Test
    fun `a project reached through a symlink is the same project`() {
        val real = Files.createDirectories(dir.resolve("p/sub"))
        Files.writeString(dir.resolve("p/s.json"), "{}")
        val link = Files.createSymbolicLink(dir.resolve("link"), dir.resolve("p"))

        val viaLink = LocalSchemas.refFor(link.resolve("sub/doc.json"), "../s.json", link)
        assertEquals("file:${dir.resolve("p/s.json").toRealPath()}", viaLink?.id)
        // A real folder as the root of a document that is reached through the link, and the other way round.
        assertEquals(viaLink, LocalSchemas.refFor(link.resolve("sub/doc.json"), "../s.json", dir.resolve("p")))
        assertEquals(viaLink, LocalSchemas.refFor(real.resolve("doc.json"), "../s.json", link))
        assertNull(LocalSchemas.refFor(link.resolve("sub/doc.json"), "../../p/../outside.json", link))
    }

    @Test
    fun `a pipe is not read, it would block`() {
        val fifo = dir.resolve("pipe.json")
        assumeTrue(runCatching { ProcessBuilder("mkfifo", fifo.toString()).start().waitFor() == 0 }.getOrDefault(false))
        assertTimeoutPreemptively(Duration.ofSeconds(5)) { assertNull(LocalSchemas.read(fifo)) }
    }

    @Test
    fun `a document in the root folder has no folder to read from`() {
        assertNull(LocalSchemas.refFor(Path.of("/"), "s.json", null))
    }

    @Test
    fun `a path that is no valid path gives nothing`() {
        assertNull(LocalSchemas.refFor(dir.resolve("doc.json"), "a\u0000b.json", dir))
    }

    @Test
    fun `a ref names its file only with the file prefix`() {
        val file = dir.resolve("s.json")
        assertEquals(file, LocalSchemas.pathOf(SchemaRef("file:$file", "s", null, SchemaOrigin.LOCAL_FILE)))
        assertNull(LocalSchemas.pathOf(SchemaRef("$file", "s", null, SchemaOrigin.LOCAL_FILE)))
        assertNull(LocalSchemas.pathOf(SchemaRef("catalog:x", "s", null, SchemaOrigin.LOCAL_FILE)))
        assertNull(LocalSchemas.pathOf(SchemaRef("file:a\u0000b", "s", null, SchemaOrigin.LOCAL_FILE)))
    }

    @Test
    fun `a file is readable up to exactly five mebibytes`() {
        val file = dir.resolve("s.json")
        Files.write(file, ByteArray(LocalSchemas.MAX_BYTES.toInt()) { ' '.code.toByte() })
        assertTrue(LocalSchemas.isReadable(file))
        assertEquals(LocalSchemas.MAX_BYTES.toInt(), LocalSchemas.read(file)?.length)
        Files.write(file, ByteArray(LocalSchemas.MAX_BYTES.toInt() + 1) { ' '.code.toByte() })
        assertFalse(LocalSchemas.isReadable(file))
        assertNull(LocalSchemas.read(file))
    }

    @Test
    fun `a folder and a missing file are not readable`() {
        assertFalse(LocalSchemas.isReadable(dir))
        assertNull(LocalSchemas.read(dir))
        assertFalse(LocalSchemas.isReadable(dir.resolve("missing.json")))
        assertNull(LocalSchemas.read(dir.resolve("missing.json")))
    }

    @Test
    fun `the text is decoded as UTF-8`() {
        val file = dir.resolve("s.json")
        Files.writeString(file, "{\"title\":\"ä€\"}")
        assertEquals("{\"title\":\"ä€\"}", LocalSchemas.read(file))
    }
}
