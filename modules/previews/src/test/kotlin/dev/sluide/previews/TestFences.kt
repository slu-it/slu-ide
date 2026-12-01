package dev.sluide.previews

import dev.sluide.editors.mermaidrendering.DiagramDrawer
import dev.sluide.editors.mermaidrendering.WebViewDiagramDrawer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.previews.markdown.MermaidFenceRenderer

/** The fence renderers of the app, for viewers and renderers under test. */
internal object TestFences {
    /** As Spring builds this module's: Mermaid for an export in an offscreen WebView (PlantUML is plantuml-editor's). */
    val registry: FenceRenderers by lazy { FenceRenderers(listOf(MermaidFenceRenderer())) }

    /** With Mermaid for an export drawn by [mermaid]. */
    fun with(mermaid: DiagramDrawer = WebViewDiagramDrawer()) = FenceRenderers(listOf(MermaidFenceRenderer(mermaid)))

    /** A view's sessions of the [registry] that never render again. */
    fun sessions(): FenceSessions = registry.sessions({}, Runnable::run)
}
