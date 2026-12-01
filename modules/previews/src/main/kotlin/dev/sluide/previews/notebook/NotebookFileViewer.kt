package dev.sluide.previews.notebook

import dev.sluide.fileviewers.CoreHighlighters
import dev.sluide.fileviewers.FileViewHost
import dev.sluide.fileviewers.SyntaxHighlighter
import dev.sluide.fileviewers.SyntaxHighlighters
import dev.sluide.previews.loadPage
import dev.sluide.previews.preview.FenceRenderers
import dev.sluide.previews.preview.Preview
import dev.sluide.previews.preview.PreviewFileViewer
import dev.sluide.previews.preview.PreviewMode
import dev.sluide.textediting.CommentSyntax
import javafx.application.Platform
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows Jupyter notebooks (`.ipynb`) rendered ([NotebookRenderer]), with their JSON source one click away; fences in
 * Markdown cells are drawn by the [fences] that draw their language (PlantUML, Mermaid), each view having its own
 * [NotebookPreview].
 */
@Component
class NotebookFileViewer(
    private val highlighters: SyntaxHighlighters,
    private val fences: FenceRenderers,
) : PreviewFileViewer(
        setOf("ipynb"),
        CoreHighlighters.json,
        // Never shown: every view gets its own preview (newPreview).
        NotebookPreview(fences, highlighters::forLanguage),
        CommentSyntax.NONE,
    ) {
    override fun newPreview(): Preview = NotebookPreview(fences, highlighters::forLanguage)
}

/**
 * The notebook with its stored outputs; its JSON lines do not match cells, so it does not scroll with the source. One
 * per view ([attach]), with its own sessions of the [fences] for the fences of Markdown cells, which draw in the
 * background: the view renders again when a drawing is there. Calls are on the FX thread, which [runLater] goes back
 * to.
 */
internal class NotebookPreview(
    fences: FenceRenderers,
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

    /** The page of the notebook [text], a file in [folder]. */
    fun page(
        text: String,
        folder: Path,
        dark: Boolean,
    ): String = NotebookRenderer.render(text, folder, highlighters, dark, sessions)

    override val defaultMode get() = PreviewMode.PREVIEW
}
