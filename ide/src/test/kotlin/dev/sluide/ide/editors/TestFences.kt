package dev.sluide.ide.editors

import dev.sluide.editors.plantuml.preview.PlantUmlFenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.MarkdownRendering
import dev.sluide.ide.TestHighlighters
import dev.sluide.previews.markdown.CommonMarkRendering
import dev.sluide.previews.markdown.MermaidFenceRenderer

/** The fence renderers of the app, for the viewers under test. */
internal object TestFences {
    /** As Spring builds them. */
    val registry: FenceRenderers by lazy { FenceRenderers(listOf(PlantUmlFenceRenderer(), MermaidFenceRenderer())) }

    /** The app's Markdown for other pages, its fences drawn by [fences]. */
    fun rendering(fences: FenceRenderers = registry): MarkdownRendering =
        CommonMarkRendering(TestHighlighters.registry, fences)
}
