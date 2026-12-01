package dev.sluide.editors.mermaidrendering

import dev.sluide.editors.preview.PageAsset

/**
 * What a page that draws Mermaid diagrams loads: its stylesheet, Mermaid (bundled in `vendor/mermaid`,
 * versions in its `README.md`) and the script that draws the page's diagrams (`mermaid.js`, `sluide.renderDiagrams`).
 * The Markdown pages with a ` ```mermaid ` fence (`MermaidFences` of mermaid-editor) and the Mermaid file's page
 * ([MermaidPreview]) load it, and through that page the Bicep and workflow graphs.
 */
object MermaidAssets {
    val STYLE = PageAsset("/dev/sluide/editors/mermaidrendering/mermaid.css", PageAsset.Kind.STYLE)

    val LIBRARY = PageAsset("/dev/sluide/editors/mermaidrendering/vendor/mermaid/mermaid.min.js", PageAsset.Kind.SCRIPT)

    val SCRIPT =
        PageAsset("/dev/sluide/editors/mermaidrendering/mermaid.js", PageAsset.Kind.SCRIPT, "sluide.renderDiagrams();")

    /** In the order a page loads them. */
    val all = listOf(STYLE, LIBRARY, SCRIPT)
}
