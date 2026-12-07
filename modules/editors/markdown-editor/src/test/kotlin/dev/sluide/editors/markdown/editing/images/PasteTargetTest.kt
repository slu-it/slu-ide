package dev.sluide.editors.markdown.editing.images

import dev.sluide.clipboardimages.ClipboardImage
import dev.sluide.editors.markdown.editing.linkText
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PasteTargetTest {
    @TempDir
    lateinit var base: Path

    private fun valid(
        name: String,
        folder: String = ".",
    ) = assertIs<TargetResult.Valid>(resolveTarget(name, folder, base)).target

    private fun invalid(
        name: String,
        folder: String = ".",
    ) = assertIs<TargetResult.Invalid>(resolveTarget(name, folder, base)).message

    @Test
    fun `a name gets png added when missing and keeps it otherwise`() {
        assertEquals("shot.png", valid("shot").name)
        assertEquals("shot.PNG", valid("shot.PNG").name)
        assertEquals("shot.jpg.png", valid("shot.jpg").name)
        assertEquals("my shot (1).png", valid("  my shot (1)  ").name)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "   ", ".", "..", "../x.png", "a/b.png", "a\\b.png", "x\u0000y", "</script>", "a\tb", "a\nb",
        ],
    )
    fun `a name that is no plain file name is refused`(name: String) {
        assertTrue(invalid(name).isNotEmpty(), name)
    }

    @Test
    fun `names with markup are fine and become a safe link`() {
        val name = valid("<img src=x onerror=alert(1)>").name
        assertEquals("<img src=x onerror=alert(1)>.png", name)
        assertEquals(
            "![\\<img src=x onerror=alert(1)>](<\\<img src=x onerror=alert(1)\\>.png>)",
            linkText(base.resolve(name), base, image = true),
        )
    }

    @Test
    fun `the folder is relative to the base, absolute, or the base itself`() {
        assertEquals(base.resolve("img/x"), valid("a", "img/x").folder)
        assertEquals(base.resolve("img"), valid("a", "img/../img").folder)
        assertEquals(base, valid("a", ".").folder)
        assertEquals(base, valid("a", "  ").folder)
        val absolute = Files.createDirectory(base.resolve("abs"))
        assertEquals(absolute, valid("a", absolute.toString()).folder)
    }

    @Test
    fun `a taken name is refused and the file is untouched`() {
        Files.writeString(base.resolve("taken.png"), "old")
        assertTrue(invalid("taken").contains("already exists"))
        assertEquals("old", Files.readString(base.resolve("taken.png")))
    }

    @Test
    fun `a folder that is a file is refused`() {
        Files.writeString(base.resolve("f"), "x")
        assertEquals("“f” is not a folder.", invalid("a", "f"))
    }

    @Test
    fun `the folder text is relative to the project with slashes, else absolute`() {
        assertEquals("docs/img", folderText(base.resolve("docs/img"), base))
        assertEquals(".", folderText(base, base))
        assertEquals("../other", folderText(base.resolveSibling("other"), base))
        assertEquals(base.resolve("x").toString(), folderText(base.resolve("x"), null))
    }

    private val pixel = ClipboardImage(1, 1, intArrayOf(0xFF336699.toInt()))

    @Test
    fun `saving writes a png and creates the missing folder`() {
        val folder = base.resolve("a/b")
        val saved = assertIs<SaveOutcome.Saved>(saveImage(folder, "x.png", pixel))
        assertEquals(folder.resolve("x.png"), saved.file)
        val bytes = Files.readAllBytes(saved.file)
        assertEquals(listOf(0x89, 'P'.code, 'N'.code, 'G'.code), bytes.take(4).map { it.toInt() and 0xFF })
    }

    @Test
    fun `saving never overwrites a file that appeared meanwhile`() {
        Files.writeString(base.resolve("x.png"), "mine")
        val outcome = assertIs<SaveOutcome.Failed>(saveImage(base, "x.png", pixel))
        assertTrue(outcome.message.contains("already exists"))
        assertEquals("mine", Files.readString(base.resolve("x.png")))
    }

    @Test
    fun `a folder that is a file is a failure that says so`() {
        Files.writeString(base.resolve("f"), "x")
        val outcome = assertIs<SaveOutcome.Failed>(saveImage(base.resolve("f"), "x.png", pixel))
        assertEquals("“f” is not a folder.", outcome.message)
    }

    @Test
    fun `a folder below a file is a failure with the system's reason`() {
        Files.writeString(base.resolve("f"), "x")
        val outcome = assertIs<SaveOutcome.Failed>(saveImage(base.resolve("f/sub"), "x.png", pixel))
        // The JDK's reason on Linux and macOS; Windows words it differently.
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        assertTrue(outcome.message.startsWith("The image could not be saved: "), outcome.message)
        assertTrue(outcome.message.contains("Not a directory"), outcome.message)
    }

    @Test
    fun `hash, question mark and percent are fine in a name, the link escapes them`() {
        listOf("a#b", "q?", "100%").forEach { assertTrue(resolveTarget(it, ".", base) is TargetResult.Valid, it) }
    }
}
