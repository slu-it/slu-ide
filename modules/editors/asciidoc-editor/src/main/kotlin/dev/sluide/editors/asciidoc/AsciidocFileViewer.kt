package dev.sluide.editors.asciidoc

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.preview.AsciidocPreview
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.textediting.CommentSyntax
import javafx.application.Platform
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows AsciiDoc documents (`.adoc`, `.asciidoc`) as highlighted source beside a preview rendered by Asciidoctor
 * ([AsciidocPreview], ADR 0210); each view gets its own preview, which starts the [engine] when it attaches, draws
 * diagram blocks with the [fences] and watches the included files through [watch] (`FileWatcher.watch`), on the FX
 * thread, which [runLater] goes back to.
 */
@Component
class AsciidocFileViewer internal constructor(
    private val highlighters: SyntaxHighlighters,
    private val fences: FenceRenderers,
    private val engine: AsciidocConversions,
    private val watch: (Path, (List<Path>) -> Unit) -> AutoCloseable,
    private val runLater: (Runnable) -> Unit = Platform::runLater,
) : PreviewFileViewer(
        setOf("adoc", "asciidoc"),
        checkNotNull(highlighters.forLanguage("asciidoc")) { "no AsciiDoc highlighter in the registry" },
        // Never shown: every view gets its own preview (newPreview); it starts nothing, as only attach starts.
        preview(highlighters, fences, engine, watch, runLater),
        CommentSyntax.LINE_SLASHES,
    ) {
    @Autowired
    internal constructor(
        highlighters: SyntaxHighlighters,
        fences: FenceRenderers,
        engine: AsciidocConversions,
        fileWatcher: FileWatcher,
    ) : this(highlighters, fences, engine, fileWatcher::watch)

    /** Also for the inner name of an encrypted scratch file (`x.adoc.sluenc`). */
    override fun opensContent(name: String) = hasExtension(name)

    override fun newPreview(): Preview = preview(highlighters, fences, engine, watch, runLater)

    private companion object {
        fun preview(
            highlighters: SyntaxHighlighters,
            fences: FenceRenderers,
            engine: AsciidocConversions,
            watch: (Path, (List<Path>) -> Unit) -> AutoCloseable,
            runLater: (Runnable) -> Unit,
        ) = AsciidocPreview(engine, fences, highlighters::forLanguage, watch, runLater)
    }
}
