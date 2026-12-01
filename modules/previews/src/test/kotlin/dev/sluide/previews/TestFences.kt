package dev.sluide.previews

import dev.sluide.plantuml.Rendering
import dev.sluide.previews.markdown.CommonMarkRendering
import dev.sluide.previews.markdown.CommonMarkSession
import dev.sluide.previews.markdown.ExportRenderer
import dev.sluide.previews.markdown.MermaidFenceRenderer
import dev.sluide.previews.markdown.WebViewExportRenderer
import dev.sluide.previews.plantuml.PlantUmlFenceRenderer
import dev.sluide.previews.plantuml.PlantUmlFences
import dev.sluide.previews.preview.FenceRenderer
import dev.sluide.previews.preview.FenceRenderers
import dev.sluide.previews.preview.FenceSessions
import dev.sluide.previews.preview.MarkdownRendering
import dev.sluide.previews.preview.MarkdownSession
import java.util.concurrent.CompletableFuture

/** The fence renderers of the app, for viewers and renderers under test. */
internal object TestFences {
    /** As Spring builds them: PlantUML drawn by the app's engine, Mermaid for an export in an offscreen WebView. */
    val registry: FenceRenderers by lazy { FenceRenderers(listOf(PlantUmlFenceRenderer(), MermaidFenceRenderer())) }

    /** With PlantUML drawn by [plantUml], and Mermaid for an export by [mermaid]. */
    fun with(
        mermaid: ExportRenderer = WebViewExportRenderer(),
        plantUml: (source: String, firstLine: Int) -> CompletableFuture<Rendering>,
    ) = FenceRenderers(listOf(PlantUmlFenceRenderer(plantUml), MermaidFenceRenderer(mermaid)))

    /** The app's Markdown for other pages, its fences drawn by [fences]. */
    fun rendering(fences: FenceRenderers = registry): MarkdownRendering =
        CommonMarkRendering(TestHighlighters.lookup, fences)

    /** A view's Markdown session with the fences of [fences] (none: all fences are code). */
    fun markdown(fences: FenceSessions = FenceRenderers(emptyList()).sessions({}, Runnable::run)): MarkdownSession =
        CommonMarkSession(TestHighlighters.lookup, fences)

    /** A view's sessions of the [registry] that never render again. */
    fun sessions(): FenceSessions = registry.sessions({}, Runnable::run)

    /**
     * One view's sessions with PlantUML fences drawn as [get] has them (as `DiagramRenders.get`: null while one is
     * drawn); an export waits for nothing, it takes what [get] has.
     */
    fun plantUml(get: (source: String, firstLine: Int) -> Rendering?): FenceSessions {
        val fences = PlantUmlFences(get, { source, firstLine -> checkNotNull(get(source, firstLine)) }, {})
        val renderer =
            object : FenceRenderer by PlantUmlFenceRenderer() {
                override fun session(
                    rerender: () -> Unit,
                    runLater: (Runnable) -> Unit,
                ) = fences
            }
        return FenceRenderers(listOf(renderer)).sessions({}, Runnable::run)
    }
}
