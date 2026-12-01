package dev.sluide.previews.markdown

import dev.sluide.previews.preview.PageAsset

/**
 * What a page that draws Mermaid diagrams loads: Mermaid (bundled in `markdown/vendor/mermaid`, versions in its
 * `README.md`) and the call that draws the page's diagrams. The Markdown pages with a ` ```mermaid ` fence
 * ([MermaidFences]) and the Mermaid file's page ([MermaidPreview]) load it, and through it the Bicep and workflow graphs.
 */
internal object MermaidAssets {
    val LIBRARY =
        PageAsset(
            "/dev/sluide/previews/markdown/vendor/mermaid/mermaid.min.js",
            PageAsset.Kind.SCRIPT,
            "sluide.renderDiagrams();",
        )

    /** In the order a page loads them. */
    val all = listOf(LIBRARY)
}
