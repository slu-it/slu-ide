package dev.sluide.scratches

import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScratchFilesTest {
    @TempDir
    lateinit var temp: Path

    private val kotlin = ScratchType("Kotlin", "kt")
    private val markdown = ScratchType("Markdown", "md")

    private fun scratches() = ScratchFiles(temp.resolve("scratches"))

    @Test
    fun `a file created owner-only has rw------- permissions`() {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
        val scratches = scratches()

        val ownerOnly = scratches.create("secret", "txt.sluenc", byteArrayOf(1, 2), ownerOnly = true)

        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(ownerOnly))
        assertContentEquals(byteArrayOf(1, 2), Files.readAllBytes(ownerOnly))
    }

    @ParameterizedTest
    @CsvSource(
        "orders, orders",
        "a/b\\c:d*e?f<g>h|i, a_b_c_d_e_f_g_h_i",
        "'say \"hi\"', say _hi_",
        "..hidden, hidden",
        "'name. . ', name",
        "..., scratch",
        "'', scratch",
        "'   ', scratch",
    )
    fun `safeBaseName cleans names for files`(
        input: String,
        expected: String,
    ) {
        assertEquals(expected, safeBaseName(input))
    }

    @Test
    fun `safeBaseName replaces control characters and caps the length`() {
        assertEquals("a_b_c", safeBaseName("a\nb\u0000c"))
        assertEquals("a".repeat(60), safeBaseName("a".repeat(150)))
        assertEquals("a".repeat(59), safeBaseName("a".repeat(59) + " ".repeat(10) + "b"))
        // A surrogate pair at the cap stays whole or goes whole.
        assertEquals("a".repeat(59) + "\uD83D\uDE00", safeBaseName("a".repeat(59) + "\uD83D\uDE00\uD83D\uDE00"))
        assertEquals("a".repeat(60), safeBaseName("a".repeat(60) + "\uD83D\uDE00"))
    }

    @Test
    fun `types are unique by name and extension`() {
        assertEquals(SCRATCH_TYPES.size, SCRATCH_TYPES.map { it.name }.toSet().size)
        assertEquals(SCRATCH_TYPES.size, SCRATCH_TYPES.map { it.extension }.toSet().size)
    }

    @Test
    fun `the JShell type comes right after Java`() {
        val names = SCRATCH_TYPES.map { it.name }

        assertEquals("JShell", names[names.indexOf("Java") + 1])
        assertEquals("jsh", SCRATCH_TYPES.single { it.name == "JShell" }.extension)
    }

    @Test
    fun `the AsciiDoc types come right after the Markdown ones`() {
        val names = SCRATCH_TYPES.map { it.name }
        assertEquals(names.indexOf("Markdown") + 1, names.indexOf("AsciiDoc"))
        assertEquals("adoc", SCRATCH_TYPES.single { it.name == "AsciiDoc" }.extension)
        val encrypted = ENCRYPTED_SCRATCH_TYPES.map { it.name }
        assertEquals(encrypted.indexOf("Markdown (encrypted)") + 1, encrypted.indexOf("AsciiDoc (encrypted)"))
        val type = ENCRYPTED_SCRATCH_TYPES.single { it.name == "AsciiDoc (encrypted)" }
        assertEquals("adoc.sluenc", type.extension)
        assertEquals(true, type.encrypted)
    }

    @Test
    fun `the PlantUML type comes right after Mermaid`() {
        val names = SCRATCH_TYPES.map { it.name }

        assertEquals("PlantUML", names[names.indexOf("Mermaid") + 1])
        assertEquals("puml", SCRATCH_TYPES.single { it.name == "PlantUML" }.extension)
    }

    @Test
    fun `the constructor does not touch the disk and create makes the folder`() {
        val files = scratches()
        assertFalse(Files.exists(files.folder))
        val created = files.create(kotlin)
        assertTrue(Files.isDirectory(files.folder))
        assertEquals(files.folder.resolve("scratch.kt"), created)
    }

    @Test
    fun `create numbers files by the lowest free number`() {
        val files = scratches()
        assertEquals("scratch.kt", files.create(kotlin).fileName.toString())
        assertEquals("scratch_1.kt", files.create(kotlin).fileName.toString())
        assertEquals("scratch_2.kt", files.create(kotlin).fileName.toString())
        Files.delete(files.folder.resolve("scratch_1.kt"))
        assertEquals("scratch_1.kt", files.create(kotlin).fileName.toString())
        assertEquals("scratch_3.kt", files.create(kotlin).fileName.toString())
    }

    @Test
    fun `only names of the rule count`() {
        val files = scratches()
        files.ensureFolder()
        Files.createFile(files.folder.resolve("scratch_1.kt"))
        assertEquals("scratch.kt", files.create(kotlin).fileName.toString())
    }

    @Test
    fun `existing entries, folders too, are skipped`() {
        val files = scratches()
        files.ensureFolder()
        Files.createDirectory(files.folder.resolve("scratch.md"))
        Files.createFile(files.folder.resolve("scratch_1.md"))
        Files.createFile(files.folder.resolve("scratch_2.md"))
        assertEquals("scratch_3.md", files.create(markdown).fileName.toString())
    }

    @Test
    fun `create sets the last type`() {
        val files = scratches()
        assertNull(files.lastType)
        files.create(markdown)
        assertEquals(markdown, files.lastType)
    }

    @Test
    fun `create with a base name numbers like the types and writes the content as UTF-8`() {
        val files = scratches()
        val first = files.create("x", "txt", "a\nä€\n")
        assertEquals("x.txt", first.fileName.toString())
        assertEquals("a\nä€\n", Files.readString(first, Charsets.UTF_8))
        assertEquals("x_1.txt", files.create("x", "txt").fileName.toString())
        assertEquals(0L, Files.size(files.folder.resolve("x_1.txt")))
        assertEquals("scratch.txt", files.create(ScratchType("Plain Text", "txt")).fileName.toString())
    }

    @Test
    fun `contains is true strictly below the folder`() {
        val files = scratches()
        assertTrue(files.contains(files.folder.resolve("a.txt")))
        assertTrue(files.contains(files.folder.resolve("x/../a.txt")))
        assertFalse(files.contains(files.folder))
        assertFalse(files.contains(files.folder.resolve("..")))
        assertFalse(files.contains(files.folder.resolveSibling("scratches2/a.txt")))
        assertFalse(files.contains(temp.resolve("other.txt")))
        assertFalse(files.contains(files.folder.resolve("../other.txt")))
    }

    @Test
    fun `changes only in the scratches folder count as scratch changes, none is a manual refresh`() {
        val files = scratches()
        val scratch = files.folder.resolve("scratch.kt")

        assertTrue(files.onlyScratches(listOf(scratch, files.folder)))
        assertTrue(files.onlyScratches(listOf(files.folder.resolve("x/.."))))
        assertFalse(files.onlyScratches(listOf(scratch, temp.resolve("a.txt"))))
        assertFalse(files.onlyScratches(emptyList()), "a manual refresh")
    }

    @Test
    fun `deleteIfEmpty deletes only an empty contained file`() {
        val files = scratches()
        val empty = files.create(kotlin)
        val full = files.create(kotlin).also { Files.writeString(it, "x") }
        val folder = Files.createDirectory(files.folder.resolve("dir"))
        val outside = Files.createFile(temp.resolve("outside.txt"))

        assertTrue(files.deleteIfEmpty(empty))
        assertFalse(Files.exists(empty))
        assertFalse(files.deleteIfEmpty(full))
        assertTrue(Files.exists(full))
        assertFalse(files.deleteIfEmpty(folder))
        assertTrue(Files.exists(folder))
        assertFalse(files.deleteIfEmpty(outside))
        assertTrue(Files.exists(outside))
        assertFalse(files.deleteIfEmpty(empty), "missing")
    }

    private val encrypted = ScratchType("Markdown (encrypted)", "md.sluenc", encrypted = true)

    @Test
    fun `the bytes overload names like the string one and writes the exact bytes`() {
        val files = scratches()
        val bytes = byteArrayOf(0, -1, 0x53, 0x10, -128)
        val first = files.create("scratch", "md.sluenc", bytes)
        val second = files.create("scratch", "md.sluenc", bytes)
        assertEquals("scratch.md.sluenc", first.fileName.toString())
        assertEquals("scratch_1.md.sluenc", second.fileName.toString())
        assertContentEquals(bytes, Files.readAllBytes(first))
        assertNull(files.lastType)
    }

    @Test
    fun `create refuses an encrypted type`() {
        assertFailsWith<IllegalArgumentException> { scratches().create(encrypted) }
    }

    @Test
    fun `deleteIfEncryptedEmpty deletes a non-empty sluenc file in the folder`() {
        val files = scratches()
        val file = files.create("scratch", "md.SLUENC", byteArrayOf(1, 2, 3))
        assertTrue(files.deleteIfEncryptedEmpty(file, byteArrayOf(1, 2, 3)))
        assertFalse(Files.exists(file))
    }

    @Test
    fun `deleteIfEncryptedEmpty keeps a file whose bytes differ from the expected ones`() {
        val files = scratches()
        val file = files.create("scratch", "md.sluenc", byteArrayOf(1, 2, 3))
        assertFalse(files.deleteIfEncryptedEmpty(file, byteArrayOf(1, 2, 4)))
        assertTrue(Files.exists(file))
        assertTrue(files.deleteIfEncryptedEmpty(file, byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `deleteIfEncryptedEmpty refuses what is not a contained sluenc file`() {
        val files = scratches()
        val plain = files.create("scratch", "md", byteArrayOf(1))
        val outside = Files.write(temp.resolve("outside.md.sluenc"), byteArrayOf(1))
        val dir = Files.createDirectory(files.folder.resolve("dir.sluenc"))
        assertFalse(files.deleteIfEncryptedEmpty(plain, byteArrayOf(1)), "no .sluenc name")
        assertFalse(files.deleteIfEncryptedEmpty(outside, byteArrayOf(1)))
        assertFalse(files.deleteIfEncryptedEmpty(dir, byteArrayOf(1)))
        assertTrue(Files.exists(plain) && Files.exists(outside) && Files.exists(dir))
    }

    @Test
    fun `deleteIfEncryptedEmpty does not follow a link`() {
        val files = scratches()
        files.ensureFolder()
        val target = Files.write(temp.resolve("target.md.sluenc"), byteArrayOf(1))
        val link = files.folder.resolve("link.md.sluenc")
        symlink(link, target)
        assertFalse(files.deleteIfEncryptedEmpty(link, byteArrayOf(1)))
        assertTrue(Files.exists(link, LinkOption.NOFOLLOW_LINKS))
        assertTrue(Files.exists(target))
    }

    private fun symlink(
        link: Path,
        target: Path,
    ) {
        try {
            Files.createSymbolicLink(link, target)
        } catch (e: UnsupportedOperationException) {
            Assumptions.abort("no symbolic links: $e")
        } catch (e: IOException) {
            Assumptions.abort("no symbolic links: $e")
        }
    }

    @Test
    fun `deleteIfEmpty does not follow a link`() {
        val files = scratches()
        files.ensureFolder()
        val target = Files.createFile(temp.resolve("target.txt"))
        val link = files.folder.resolve("link.txt")
        symlink(link, target)
        assertFalse(files.deleteIfEmpty(link))
        assertTrue(Files.exists(link, LinkOption.NOFOLLOW_LINKS))
        assertTrue(Files.exists(target))
    }

    @Test
    fun `deleteIfEmpty keeps a file below a symlinked subfolder that leads out`() {
        val files = scratches()
        files.ensureFolder()
        val project = Files.createDirectory(temp.resolve("project"))
        val empty = Files.createFile(project.resolve("empty.txt"))
        symlink(files.folder.resolve("linked"), project)
        assertFalse(files.deleteIfEmpty(files.folder.resolve("linked/empty.txt")))
        assertTrue(Files.exists(empty))
    }

    @Test
    fun `deleteIfEmpty deletes an empty file in a real subfolder`() {
        val files = scratches()
        files.ensureFolder()
        val file = Files.createFile(Files.createDirectory(files.folder.resolve("sub")).resolve("a.txt"))
        assertTrue(files.deleteIfEmpty(file))
    }

    @Test
    fun `deleteIfEmpty answers false when the file cannot be deleted`() {
        val files = scratches()
        val file = files.create(kotlin)
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
        Files.setPosixFilePermissions(files.folder, PosixFilePermissions.fromString("r-xr-xr-x"))
        try {
            Assumptions.assumeFalse(Files.isWritable(files.folder), "running as root")
            assertFalse(files.deleteIfEmpty(file))
            assertTrue(Files.exists(file))
        } finally {
            Files.setPosixFilePermissions(files.folder, PosixFilePermissions.fromString("rwxr-xr-x"))
        }
    }

    @Test
    fun `create works when the folder is a symlink`() {
        val real = Files.createDirectory(temp.resolve("real"))
        val link = temp.resolve("link")
        symlink(link, real)
        val files = ScratchFiles(link)
        assertEquals(link.resolve("scratch.kt"), files.create(kotlin))
        assertTrue(Files.exists(real.resolve("scratch.kt")))
        assertEquals(link.resolve("scratch_1.kt"), files.create(kotlin))
    }
}
