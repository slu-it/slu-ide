package dev.sluide.editors.markdown

import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.LiveCost
import dev.sluide.editors.preview.LiveUpdate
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
 * view renders again (in place, ADR 0209). Its pages are [built][build] on the view's build thread, the only thread
 * that touches the sessions' page state (the fences of the page being built, the drawings kept while editing): the
 * view never calls [load] for a preview that updates in place. [attach], [detach] and the rerender run on the FX
 * thread, which [runLater] goes back to.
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

    /** Tests only, like [page]: the view builds the page on the build thread ([build]) and never calls this. */
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(page(text, file.parent, dark))

    /** The page of [text], a file in [folder], built on the calling thread with the sessions: tests only. */
    fun page(
        text: String,
        folder: Path,
        dark: Boolean,
    ): String = MarkdownRenderer.render(text, folder, highlighters, dark, sessions)

    override val liveUpdate get() = LiveUpdate.MORPH

    /** A morph of Markdown grows faster with the text than one of JSON (ADR 0209). */
    override val liveCost get() = LiveCost(25.0, 0.6)

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage = MarkdownRenderer.built(text, file.parent, highlighters, dark, sessions)

    override val syncsScroll get() = true

    override val maximizesFigures get() = true

    override val mirrorsHighlights get() = true

    override val jumpsToSource get() = true

    override val togglesTasks get() = true

    override fun taskBox(
        text: String,
        line: Int,
    ) = markdownTaskBox(text, line)

    override val hasOutline get() = true

    override fun outline(text: String) = MarkdownOutline.headings(text)

    override val exports by lazy { listOf(MarkdownHtmlExport(highlighters, fences)) }
}
