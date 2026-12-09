package dev.sluide.editors.markdown.editing.images

import dev.sluide.clipboardimages.ClipboardImage
import dev.sluide.clipboardimages.pngBytes
import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.editing.MarkdownLinkSyntax
import dev.sluide.editors.preview.LinkTarget
import dev.sluide.editors.preview.resolveLink
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The links [MarkdownLinkSyntax] writes for names with `#`, `?` and `%` are the ones the preview resolves, links and images. */
class LinkEncodingTest {
    @TempDir
    lateinit var folder: Path

    private val windows = System.getProperty("os.name").startsWith("Windows")

    private fun destinationOf(markdown: String) = markdown.substringAfter("](").removeSuffix(")")

    @ParameterizedTest
    @ValueSource(
        strings = [
            "a#b.md", "100%.md", "q?.md", "50%25.md", "a%23b.md",
            "a[1].md", "x{y}.md", "a^b.md", "a|b.md", "a<b>.md", "a:b.md",
        ],
    )
    fun `a link to such a file resolves to the file`(name: String) {
        assumeFalse(windows && name.any { it in "?|<>:" }, "Windows has none of ? | < > : in names")
        val file = Files.writeString(folder.resolve(name), "x")

        val markdown = MarkdownLinkSyntax.fileLink(name, file, folder)

        assertEquals(LinkTarget.File(file), resolveLink(destinationOf(markdown), folder))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "a#b.png", "100%.png", "q?.png", "a[1].png", "x{y}.png",
            "a^b.png", "a|b.png", "a<b>.png", "a:b.png",
        ],
    )
    fun `an image of such a name is embedded in the rendered page`(name: String) {
        assumeFalse(windows && name.any { it in "?|<>:" }, "Windows has none of ? | < > : in names")
        val file = Files.write(folder.resolve(name), pngBytes(ClipboardImage(1, 1, intArrayOf(0xFF336699.toInt()))))

        val markdown = MarkdownLinkSyntax.image(name.substringBeforeLast('.'), file, folder, block = false)
        val src = MarkdownRenderer.body(markdown, folder, { null }).select("img").attr("src")

        assertTrue(src.startsWith("data:image/png"), "$markdown became $src")
    }
}
