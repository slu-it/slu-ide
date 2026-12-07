package dev.sluide.editors.markdown

import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.application.Platform
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows Markdown documents (`.md`, `.markdown`) as highlighted source beside a rendered preview (ADR 0016); see
 * [MarkdownRenderer]. Fences are drawn by the [fences] that draw their language (PlantUML, Mermaid); each view gets its
 * own [MarkdownPreview].
 */
@Component
class MarkdownFileViewer(
    private val highlighters: SyntaxHighlighters,
    private val fences: FenceRenderers,
) : PreviewFileViewer(
        setOf("md", "markdown"),
        checkNotNull(highlighters.forLanguage("markdown")),
        // Never shown: every view gets its own preview (newPreview).
        MarkdownPreview(fences, highlighters::forLanguage),
        CommentSyntax.XML,
    ) {
    override fun opensContent(name: String) = hasExtension(name)

    override fun newPreview(): Preview = MarkdownPreview(fences, highlighters::forLanguage)
}

/**
 * Markdown rendered by [MarkdownRenderer], scrolling with the source; one per view ([attach]), with its own sessions of
 * the [fences], which draw in the background: a fence says "Drawing the diagram…" until its drawing is there, then the
 * view renders again (as for a save: the page keeps its place). Calls are on the FX thread, which [runLater] goes back
 * to.
 */
internal class MarkdownPreview(
    private val fences: FenceRenderers,
    private val highlighters: (String) -> SyntaxHighlighter?,
    runLater: (Runnable) -> Unit = Platform::runLater,
) : Preview {
    private var rerender: () -> Unit = {}

    private val sessions = fences.sessions({ rerender() }, runLater)

    override fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {
        this.rerender = rerender
    }

    override fun detach() = sessions.close()

    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(page(text, file.parent, dark))

    /** The page of [text], a file in [folder]. */
    fun page(
        text: String,
        folder: Path,
        dark: Boolean,
    ): String = MarkdownRenderer.render(text, folder, highlighters, dark, sessions)

    override val syncsScroll get() = true

    override val mirrorsHighlights get() = true

    override val jumpsToSource get() = true

    override val hasOutline get() = true

    override fun outline(text: String) = MarkdownOutline.headings(text)

    override val exports by lazy { listOf(MarkdownHtmlExport(highlighters, fences)) }
}
