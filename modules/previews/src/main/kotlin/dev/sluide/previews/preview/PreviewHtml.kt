package dev.sluide.previews.preview

import dev.sluide.previews.image.imageTypes
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.io.IOException
import java.nio.file.Path
import java.util.Base64
import kotlin.io.path.extension
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes

/**
 * The sanitiser of HTML that previews show from a user's files (rendered Markdown with the HTML written in it, HTML
 * outputs of notebooks): scripts, event handlers, styles, frames, forms, inputs other than checkboxes and
 * `javascript:`/`data:` links are removed, local images are embedded.
 */
internal object PreviewHtml {
    private val safelist =
        Safelist
            .relaxed()
            .addTags("del", "s", "hr", "input", "details", "summary", "kbd", "mark")
            .addAttributes(":all", "data-line", "class", "id", "align")
            .addAttributes("pre", "data-source")
            .addAttributes("span", "data-o")
            .addAttributes("input", "type", "checked", "disabled")
            .addAttributes("details", "open")
            .addProtocols("a", "href", "file")
            .addProtocols("img", "src", "file")
            .preserveRelativeLinks(true)

    private val outputSettings = Document.OutputSettings().prettyPrint(false)

    /** The largest image that is embedded in a page. */
    const val MAX_IMAGE_BYTES = 10L * 1024 * 1024

    /**
     * [html] from a file in [folder], sanitised, with local images embedded. Its `data-o` attributes are dropped: only
     * the attribute [offsets] (a name of one rendering, the Markdown preview's source offsets) becomes `data-o`.
     */
    fun sanitized(
        html: String,
        folder: Path,
        offsets: String? = null,
    ): Element {
        // The base URI only lets jsoup keep relative links; the page itself has no base, so `#part` stays on the page.
        val dirty = Jsoup.parseBodyFragment(html, folder.toUri().toString())
        dirty.select("[data-o]").removeAttr("data-o")
        if (offsets != null) {
            for (run in dirty.select("[$offsets]")) {
                run.attr("data-o", run.attr(offsets))
                run.removeAttr(offsets)
            }
        }
        val clean =
            Cleaner(safelist)
                .clean(dirty)
                .apply { outputSettings(outputSettings) }
                .body()
                .html()
        val body = Jsoup.parseBodyFragment(clean).apply { outputSettings(outputSettings) }.body()
        // `input` is allowed for task-list checkboxes; any other input would be a working control.
        body.select("input:not([type=checkbox])").remove()
        body.select("img[src]").forEach { image ->
            embeddedImage(image.attr("src"), folder)?.let { image.attr("src", it) }
        }
        return body
    }

    /** A local image at [src] (relative to [folder] or `file:`) as a `data:` URI, or `null` to keep [src]. */
    private fun embeddedImage(
        src: String,
        folder: Path,
    ): String? {
        val file = (resolveLink(src, folder) as? LinkTarget.File ?: return null).path
        val type = imageTypes[file.extension.lowercase()] ?: return null
        return try {
            if (!file.isRegularFile() || file.fileSize() > MAX_IMAGE_BYTES) return null
            "data:$type;base64," + Base64.getEncoder().encodeToString(file.readBytes())
        } catch (_: IOException) {
            null
        }
    }
}
