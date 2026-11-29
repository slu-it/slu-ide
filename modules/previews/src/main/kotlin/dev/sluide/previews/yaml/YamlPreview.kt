package dev.sluide.previews.yaml

import dev.sluide.fileviewers.FileViewHost
import dev.sluide.previews.loadPage
import dev.sluide.previews.preview.FoldState
import dev.sluide.previews.preview.Formatted
import dev.sluide.previews.preview.Preview
import dev.sluide.previews.preview.PreviewToggle
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.value.ChangeListener
import javafx.scene.web.WebEngine
import java.nio.file.Path

/**
 * The YAML as nested, foldable blocks ([YamlRenderer]), scrolling with the source. Opens side by side with the source,
 * which takes the focus (ADR 0050), so the file can be edited at once. The page's folds are read before it is replaced
 * and passed on, so they survive saving and reloading from disk (a theme change only recolours the page).
 *
 * Each view has its own: the **Resolved** toggle ([resolved], off on open, not remembered) renders the saved text with
 * aliases and merges expanded ([YamlResolve]); the folds are kept apart for the written and the resolved page, so
 * toggling back finds each as it was left. Copy Formatted always copies the file as written.
 */
internal class YamlPreview : Preview {
    private val resolved = SimpleBooleanProperty(false)

    override val toggles = listOf(PreviewToggle("Resolved", "Show aliases and << merges expanded", resolved))

    /** The closed folds of the written (`false`) and the resolved (`true`) page. */
    private val collapsed = mutableMapOf(false to emptySet<String>(), true to emptySet<String>())

    /** Whether the page in the view was rendered resolved; null before the first. */
    private var shown: Boolean? = null

    private var rerender: (() -> Unit)? = null

    private val toggled = ChangeListener<Boolean> { _, _, _ -> rerender?.invoke() }

    override fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {
        this.rerender = rerender
        resolved.addListener(toggled)
    }

    override fun detach() {
        resolved.removeListener(toggled)
        rerender = null
    }

    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) {
        val now = resolved.get()
        // The page in the engine is the one before this render, in the mode it was rendered in.
        collapsed[shown ?: now] = FoldState.read(engine)
        shown = now
        engine.loadPage(YamlRenderer.render(text, dark, collapsed.getValue(now), now))
    }

    override val syncsScroll get() = true

    override val folds get() = true

    override val copiesFormatted get() = true

    override fun formatted(text: String): Formatted = YamlText.format(text)
}
