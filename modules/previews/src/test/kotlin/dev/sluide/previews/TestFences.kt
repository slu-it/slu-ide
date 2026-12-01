package dev.sluide.previews

import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.MarkdownRendering
import dev.sluide.editors.preview.MarkdownSession
import dev.sluide.previews.markdown.CommonMarkRendering
import dev.sluide.previews.markdown.CommonMarkSession
import dev.sluide.previews.markdown.DiagramDrawer
import dev.sluide.previews.markdown.MermaidFenceRenderer
import dev.sluide.previews.markdown.WebViewDiagramDrawer

/** The fence renderers of the app, for viewers and renderers under test. */
internal object TestFences {
    /** As Spring builds this module's: Mermaid for an export in an offscreen WebView (PlantUML is plantuml-editor's). */
    val registry: FenceRenderers by lazy { FenceRenderers(listOf(MermaidFenceRenderer())) }

    /** With Mermaid for an export drawn by [mermaid]. */
    fun with(mermaid: DiagramDrawer = WebViewDiagramDrawer()) = FenceRenderers(listOf(MermaidFenceRenderer(mermaid)))

    /** The app's Markdown for other pages, its fences drawn by [fences]. */
    fun rendering(fences: FenceRenderers = registry): MarkdownRendering =
        CommonMarkRendering(TestHighlighters.lookup, fences)

    /** A view's Markdown session with the fences of [fences] (none: all fences are code). */
    fun markdown(fences: FenceSessions = FenceRenderers(emptyList()).sessions({}, Runnable::run)): MarkdownSession =
        CommonMarkSession(TestHighlighters.lookup, fences)

    /** A view's sessions of the [registry] that never render again. */
    fun sessions(): FenceSessions = registry.sessions({}, Runnable::run)
}
