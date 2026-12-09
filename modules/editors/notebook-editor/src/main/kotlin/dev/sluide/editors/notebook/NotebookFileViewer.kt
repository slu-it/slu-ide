package dev.sluide.editors.notebook

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.MarkdownRendering
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.application.Platform
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows Jupyter notebooks (`.ipynb`) rendered ([NotebookRenderer]), with their JSON source one click away; Markdown
 * cells and outputs are rendered by the [markdown] bean (the Markdown preview's, which draws their fences), each view
 * having its own [NotebookPreview]. Without the bean they show as text.
 */
@Component
class NotebookFileViewer(
    private val highlighters: SyntaxHighlighters,
    private val markdown: MarkdownRendering?,
) : PreviewFileViewer(
        setOf("ipynb"),
        CoreHighlighters.json,
        // Never shown: every view gets its own preview (newPreview).
        NotebookPreview(markdown, highlighters::forLanguage),
        CommentSyntax.NONE,
    ) {
    override fun newPreview(): Preview = NotebookPreview(markdown, highlighters::forLanguage)
}

/**
 * The notebook with its stored outputs; its JSON lines do not match cells, so it does not scroll with the source. One
 * per view ([attach]), with its own session of [markdown] for the Markdown cells and outputs, whose fences draw in the
 * background: the view renders again when a drawing is there. Its pages are [built][build] on the view's build thread
 * and loaded whole (ADR 0209), so that thread alone touches the session's page state, as for Markdown; [attach],
 * [detach] and the rerender run on the FX thread, which [runLater] goes back to.
 */
internal class NotebookPreview(
    markdown: MarkdownRendering?,
    private val highlighters: (String) -> SyntaxHighlighter?,
    runLater: (Runnable) -> Unit = Platform::runLater,
) : Preview {
    private var rerender: () -> Unit = {}

    private val session = markdown?.session({ rerender() }, runLater)

    override fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {
        this.rerender = rerender
    }

    override fun detach() {
        session?.close()
    }

    /** Tests only, like [page]: the view builds the page on the build thread ([build]) and never calls this. */
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(page(text, file.parent, dark))

    /** The page of the notebook [text], a file in [folder], built on the calling thread; tests only. */
    fun page(
        text: String,
        folder: Path,
        dark: Boolean,
    ): String = NotebookRenderer.render(text, folder, highlighters, dark, session)

    override val liveUpdate get() = LiveUpdate.RELOAD

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage = NotebookRenderer.built(text, file.parent, highlighters, dark, session)

    override val defaultMode get() = PreviewMode.PREVIEW
}
