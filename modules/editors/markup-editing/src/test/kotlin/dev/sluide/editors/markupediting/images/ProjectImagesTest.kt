package dev.sluide.editors.markupediting.images

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProjectImagesTest {
    @TempDir
    lateinit var root: Path

    private fun touch(relative: String): Path {
        val file = root.resolve(relative)
        Files.createDirectories(file.parent)
        return Files.writeString(file, "x")
    }

    private fun names(scan: ImageScan) = scan.files.map { root.relativize(it).joinToString("/") }

    @Test
    fun `the image types are recognised by extension in any case`() {
        listOf("png", "jpg", "jpeg", "gif", "svg", "webp", "bmp", "ico").forEach { ext ->
            assertTrue(isImageFile(Path.of("a.$ext")), ext)
            assertTrue(isImageFile(Path.of("A.${ext.uppercase()}")), ext)
        }
        listOf("a.txt", "png", "a.png.bak", "a.md").forEach { assertFalse(isImageFile(Path.of(it)), it) }
        assertFalse(isImageFile(Path.of("/")), "a path without a file name")
    }

    @Test
    fun `the scan finds images and no other files`() {
        touch("a.png")
        touch("notes.txt")
        touch("img/b.JPG")
        assertEquals(setOf("a.png", "img/b.JPG"), names(scanImages(root, root)).toSet())
    }

    @Test
    fun `dot folders and the build folders are skipped`() {
        touch("ok/a.png")
        listOf(".git", ".hidden", "node_modules", "build", "target", "out", "dist").forEach { touch("$it/x.png") }
        touch("ok/build/y.png")
        assertEquals(listOf("ok/a.png"), names(scanImages(root, root)))
    }

    @Test
    fun `a dot folder as the root itself is scanned`() {
        val dotRoot = root.resolve(".work")
        Files.createDirectories(dotRoot)
        Files.writeString(dotRoot.resolve("a.png"), "x")
        assertEquals(1, scanImages(dotRoot, dotRoot).files.size)
    }

    @Test
    fun `symbolic links are not followed`() {
        touch("real/a.png")
        val outside = Files.createTempDirectory("outside")
        Files.writeString(outside.resolve("o.png"), "x")
        try {
            Files.createSymbolicLink(root.resolve("link"), outside)
            Files.createSymbolicLink(root.resolve("file.png"), root.resolve("real/a.png"))
        } catch (e: UnsupportedOperationException) {
            assumeTrue(false, "no symbolic links: $e")
        }
        assertEquals(listOf("real/a.png"), names(scanImages(root, root)))
    }

    @Test
    fun `the scan stops at the limit and says so`() {
        repeat(3) { touch("p$it.png") }
        val capped = scanImages(root, root, limit = 2)
        assertEquals(2, capped.files.size)
        assertTrue(capped.capped)
        val exact = scanImages(root, root, limit = 3)
        assertEquals(3, exact.files.size)
        assertFalse(exact.capped)
    }

    @Test
    fun `a cancelled scan stops`() {
        repeat(3) { touch("p$it.png") }
        assertEquals(emptyList(), scanImages(root, root, cancelled = { true }).files)
    }

    @Test
    fun `images nearest the document's folder come first, then by path`() {
        touch("docs/b.png")
        touch("docs/a.png")
        touch("docs/img/c.png")
        touch("logo.png")
        touch("z/deep/er/d.png")
        val sorted = names(scanImages(root, root.resolve("docs")))
        assertEquals(listOf("docs/a.png", "docs/b.png", "docs/img/c.png", "logo.png", "z/deep/er/d.png"), sorted)
    }

    @Test
    fun `the choices show the path from the document's folder and its folder`() {
        touch("docs/img/c.png")
        touch("logo.png")
        touch("docs/a.png")
        val folder = root.resolve("docs")
        val choices = imageChoices(scanImages(root, folder), folder)
        assertEquals(listOf("a.png", "img/c.png", "../logo.png"), choices.map { it.label })
        assertEquals(listOf(".", "img", ".."), choices.map { it.detail })
        assertEquals(root.resolve("logo.png"), choices[2].file)
    }

    @Test
    fun `an unreadable folder is skipped and the rest is still found`() {
        touch("ok/a.png")
        touch("locked/b.png")
        val locked = root.resolve("locked")
        try {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"))
        } catch (e: UnsupportedOperationException) {
            assumeTrue(false, "no POSIX permissions: $e")
        }
        try {
            assumeTrue(!Files.isReadable(locked), "the folder stays readable (running as root)")
            assertEquals(listOf("ok/a.png"), names(scanImages(root, root)))
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"))
        }
    }

    @Test
    fun `a project reached through a symbolic link is scanned, the hits listed under the link`() {
        touch("real/docs/a.png")
        touch("real/.hidden/x.png")
        val link = root.resolve("link")
        try {
            Files.createSymbolicLink(link, root.resolve("real"))
        } catch (e: UnsupportedOperationException) {
            assumeTrue(false, "no symbolic links: $e")
        }
        val scan = scanImages(link, link.resolve("docs"))
        assertEquals(listOf(link.resolve("docs/a.png")), scan.files)
    }

    @Test
    fun `a root that does not exist has no images`() {
        assertEquals(emptyList(), scanImages(root.resolve("missing"), root).files)
    }

    @Test
    fun `a parent folder's image comes before a deeper one at the same distance count`() {
        touch("docs/x/y/z.png")
        touch("logo.png")
        assertEquals(listOf("logo.png", "docs/x/y/z.png"), names(scanImages(root, root.resolve("docs"))))
    }

    @Test
    fun `images at the same distance are ordered by their path`() {
        (9 downTo 0).forEach { touch("n$it.png") }
        assertEquals((0..9).map { "n$it.png" }, names(scanImages(root, root)))
    }
}
