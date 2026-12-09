package dev.sluide.editors.plantuml.preview

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.plantuml.engine.Diagram
import dev.sluide.editors.plantuml.engine.Rendering
import dev.sluide.editors.plantuml.engine.plantUmlBlocks
import dev.sluide.editors.plantuml.engine.plantUmlStartLine
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.PngSizeDialog
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewChoice
import dev.sluide.editors.preview.WebViewSvgRasterizer
import dev.sluide.editors.preview.loadPage
import javafx.application.Platform
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.web.WebEngine
import javafx.stage.Window
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

/**
 * A PlantUML file's diagrams ([PlantUmlPage]), drawn by [render] (the app's `PlantUml`, ADR 0193) in the background:
 * one per view ([attach]), with its own [DiagramRenders] for the whole text (first line 1, so an error's line is the
 * file's). Before the first drawing the page says "Drawing the diagram…"; while a later text is drawn the diagrams shown
 * stay as they are (no page is loaded, so zoom and scroll stay too), and the view renders again when the drawing is
 * there. An empty text shows nothing, a text without a `@start…` line says so and is not drawn. A theme change draws
 * nothing: the page holds both variants. It follows the unsaved text ([LiveUpdate.LOAD], ADR 0209): a rendering with a
 * failed diagram (a syntax error, one of several diagrams too) while a page without failures shows leaves that page
 * and is reported through [onProblem] with its first failure's message; a later rendering without failures loads and
 * reports null. A file opened with a failure shows the error page, without a notice. Asking for a text cancels the
 * drawings of older texts still waiting ([DiagramRenders.getNewest]). Calls are on the FX thread, which [runLater]
 * goes back to.
 */
internal class PlantUmlPreview(
    private val render: (source: String, firstLine: Int) -> CompletableFuture<Rendering>,
    private val runLater: (Runnable) -> Unit = Platform::runLater,
    private val ask: (Window?, Pair<Int, Int>) -> Pair<Int, Int>? = ::askPngSize,
) : Preview {
    override val liveUpdate get() = LiveUpdate.LOAD

    private var rerender: () -> Unit = {}

    /** A few texts are enough to go back to after an undo and a save; each keeps two SVGs per diagram. */
    private val renders = DiagramRenders(render, { rerender() }, runLater, cacheSize = 4)

    /** Whether the last page loaded shows diagrams, which then stay while a later text is drawn. */
    private var showsDiagrams = false

    /** Whether the page shown has diagrams, none of them failed: the one a text with a syntax error leaves in place. */
    private var showsValid = false

    /** The text of the page shown while it is valid: what an export writes for a text that left it in place. */
    private var validText = ""

    /** The text that left the valid page in place ([validText] shows for it), null once the page was replaced. */
    private var keptFor: String? = null

    /** The text whose diagrams the page shows when the view's text is [text]. */
    private fun shown(text: String): String = if (text == keptFor) validText else text

    /** The view's notice for a text that does not draw ([onProblem]). */
    private var report: ((String?) -> Unit)? = null

    private var host: () -> FileViewHost? = { null }

    /** The diagram theme the view's dropdown shows: Default on open, kept for the life of the view. */
    private val theme = SimpleObjectProperty(DiagramTheme.DEFAULT)

    /** The app's scheme, as the view last said ([themed]); what Default follows. */
    private var appDark = false

    /** The engine while its page is loaded, which [theme] tells at once, null while a page loads. */
    private var loadedPage: WebEngine? = null

    init {
        // Only the images switch: no render, no reload, so the zoom and the scroll stay.
        theme.subscribe { _ -> loadedPage?.let(::showTheme) }
    }

    override val choices =
        listOf(PreviewChoice("Theme", DiagramTheme::label, DiagramTheme.entries, theme, "Diagram colours"))

    override fun themed(
        dark: Boolean,
        page: WebEngine?,
    ) {
        appDark = dark
        loadedPage = page
        // After every load of this view's page, a new one only through the load that follows a rerender or a save.
        page?.let(::showTheme)
    }

    private fun showTheme(engine: WebEngine) {
        engine.executeScript("sluide.setDiagramTheme('${theme.value.page}')")
    }

    /** Set when the view is disposed; an export that waited for its drawing reads it on the FX thread. */
    private var disposed = false

    override fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {
        this.rerender = rerender
        this.host = host
    }

    override fun detach() {
        disposed = true
        renders.detach()
    }

    override fun onProblem(report: (String?) -> Unit) {
        this.report = report
    }

    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) {
        page(text, dark)?.let {
            loadedPage = null
            engine.loadPage(it)
        }
    }

    /** The page for [text], or null to keep the page shown, whose diagrams stay until those of [text] are there. */
    fun page(
        text: String,
        dark: Boolean,
    ): String? {
        var valid = false
        val content =
            when {
                text.isBlank() -> {
                    null
                }

                !plantUmlBlocks(text) -> {
                    PlantUmlHtml.noBlock()
                }

                else -> {
                    val rendering = renders.getNewest(text, 1)
                    val failure = rendering?.let { it.diagrams.filterIsInstance<Diagram.Failed>().firstOrNull() }
                    when {
                        rendering == null -> {
                            if (showsDiagrams) return null else PlantUmlHtml.drawing()
                        }

                        // The last fully valid page stays (also when only one of several diagrams fails).
                        failure != null && showsValid -> {
                            keptFor = text
                            report?.invoke(failure.describe())
                            return null
                        }

                        // A @start line without its @end line makes no block (and so no diagram) for PlantUML.
                        rendering.diagrams.isEmpty() && showsValid -> {
                            report?.invoke("No @end… line for the @start… at line ${plantUmlStartLine(text)}")
                            keptFor = text
                            return null
                        }

                        rendering.diagrams.isEmpty() -> {
                            PlantUmlHtml.noBlock()
                        }

                        else -> {
                            valid = failure == null
                            PlantUmlHtml.diagrams(rendering)
                        }
                    }
                }
            }
        showsDiagrams = content?.hasClass("plantuml") == true
        showsValid = valid
        keptFor = null
        if (valid) validText = text
        report?.invoke(null)
        return PlantUmlPage.render(content, dark)
    }

    override val zooms get() = true

    override val exports by lazy {
        val webView = WebViewSvgRasterizer()
        plantUmlExports(
            { source, firstLine -> render(shown(source), firstLine) },
            webView,
            webView,
            ask,
            runLater,
            { renders.peek(shown(it), 1) },
            {
                val window = host()
                if (window == null) null else window.windowService(BackgroundTasks::class.java)
            },
            { disposed },
            { theme.value.dark(appDark) },
        )
    }
}

/** Asks for the PNG's size in a dialog prefilled with the [natural] one; null if cancelled. */
internal fun askPngSize(
    owner: Window?,
    natural: Pair<Int, Int>,
): Pair<Int, Int>? = PngSizeDialog(owner, natural).showAndWait().orElse(null)
