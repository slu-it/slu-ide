package dev.sluide.editors.jsonyaml.yaml

import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FoldState
import dev.sluide.editors.preview.Formatted
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewToggle
import dev.sluide.editors.preview.loadPage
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
    private val collapsed = mutableMapOf<Boolean, Set<String>>()

    /** Whether the page in the view was rendered resolved; null before the first. */
    private var shown: Boolean? = null

    private var rerender: () -> Unit = {}

    private val toggled = ChangeListener<Boolean> { _, _, _ -> rerender() }

    override fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {
        this.rerender = rerender
        resolved.addListener(toggled)
    }

    override fun detach() {
        resolved.removeListener(toggled)
    }

    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(build(text, file, dark, root, prepare(engine)).html)

    override val liveUpdate get() = LiveUpdate.MORPH

    /** What [build] needs of the view: whether the page is resolved and its closed folds (immutable). */
    internal data class State(
        val resolved: Boolean,
        val collapsed: Set<String>,
    )

    /** The [State] for the next build, on the FX thread: reads the folds of the page shown, which [snapshot] files. */
    override fun prepare(engine: WebEngine): Any? = snapshot(FoldState.read(engine))

    /** Files the [folds] of the page shown under the mode it was rendered in, and gives the state for [resolved]. */
    internal fun snapshot(folds: Set<String>): State {
        val now = resolved.get()
        // The page in the engine is the one before this render, in the mode it was rendered in.
        collapsed[shown ?: now] = folds
        shown = now
        return State(now, collapsed[now].orEmpty())
    }

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage {
        val (resolved, folds) = state as State? ?: State(false, emptySet())
        return YamlRenderer.built(text, dark, folds, resolved)
    }

    override val syncsScroll get() = true

    override val folds get() = true

    override val copiesFormatted get() = true

    override fun formatted(text: String): Formatted = YamlText.format(text)
}
