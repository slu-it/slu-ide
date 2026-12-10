package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.asciidoctorStylesheet
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FileExport
import dev.sluide.editors.preview.HttpImageFetcher
import dev.sluide.editors.preview.ImageFetcher
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.embedRemoteImages
import dev.sluide.editors.preview.writeReplacing
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

/**
 * AsciiDoc as a self-contained HTML page `name.html` beside `name.adoc` (ADR 0210): Asciidoctor's look, always light
 * and without any script; images embedded (local ones as in the preview, remote ones downloaded through [images]); the
 * diagram blocks drawn by the sessions of [fences]; the document's `:stylesheet:` and `name.css` after the built-in
 * styles ([exportStyles]). Includes and the stylesheet are resolved inside the folder [root] gives for the file.
 */
internal class AsciidocHtmlExport(
    private val conversions: AsciidocConversions,
    highlighters: (String) -> SyntaxHighlighter?,
    private val fences: FenceRenderers,
    private val root: (Path) -> Path,
    private val images: ImageFetcher = HttpImageFetcher(),
) : FileExport {
    private val parts = AsciidocBody(highlighters)

    override val label get() = "HTML"

    override fun target(file: Path): Path = file.resolveSibling(file.nameWithoutExtension + ".html")

    override fun write(
        file: Path,
        text: String,
        target: Path,
    ): List<String> {
        val page = render(file, text)
        writeReplacing(target) { Files.writeString(it, page.html) }
        return page.problems
    }

    /** The page for [text], the content of [file]; blocking (starts the engine, downloads images), never on FX. */
    @Throws(IOException::class)
    fun render(
        file: Path,
        text: String,
    ): ExportedPage {
        if (!conversions.awaitReady { false }) {
            // awaitReady sets the flag again when the waiting thread was interrupted.
            throw IOException(
                if (Thread.currentThread().isInterrupted) "Export interrupted" else "Asciidoctor could not start",
            )
        }
        val folder = root(file)
        val result = conversions.convert(text, file, folder)
        // Sessions of their own: drawAll renders no page again and goes back to no thread.
        val (body, notDrawn, assets) =
            fences.sessions({}, {}).use { sessions ->
                val body = parts.sanitized(result, file.parent, sessions)
                val notDrawn = sessions.drawAll(body)
                // The page is light only: the dark drawings (Mermaid's, PlantUML's) are dead weight in the file.
                body.select(".diagram-dark, img.plantuml-dark").remove()
                Triple(body, notDrawn, sessions.assets())
            }
        val notEmbedded = embedRemoteImages(body, images)
        AsciidocBody.wrapContent(body)
        val styles = exportStyles(file, result, folder)
        val html =
            PreviewPage.standalone(
                body.addClass(AsciidocBody.LIGHT),
                listOf(AsciidocBody.RESET, EXPORT_STYLE) + assets,
                result.title ?: file.fileName.toString(),
                listOf(withoutRemote(asciidoctorStylesheet())) + styles.styles,
                null,
            )
        val warnings =
            result.problems.map { problem ->
                problem.line?.let { "Line ${it + 1}: " }.orEmpty() +
                    problem.message
            }
        return ExportedPage(
            html,
            notEmbedded.map { "Image not embedded: $it" } + notDrawn + styles.problems + warnings,
        )
    }
}

/**
 * An exported [html] page; [problems] are lines for the user about what it lacks (an image that could not be embedded,
 * a diagram that could not be drawn, a stylesheet left out, Asciidoctor's warnings).
 */
internal class ExportedPage(
    val html: String,
    val problems: List<String>,
)

/** The rules of the exported page alone: a drawn Mermaid diagram is centred as in the preview. */
private val EXPORT_STYLE = PageAsset("/dev/sluide/editors/asciidoc/preview/asciidoc-export.css", PageAsset.Kind.STYLE)
