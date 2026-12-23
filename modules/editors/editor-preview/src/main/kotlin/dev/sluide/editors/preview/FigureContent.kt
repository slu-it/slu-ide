package dev.sluide.editors.preview

/** What a figure of a page (an image or diagram, ADR 0219) is made of. */
internal enum class FigureKind {
    /** An `<img>` of pixels (PNG, JPEG, …). */
    BITMAP,

    /** An `<img>` of an SVG, e.g. a PlantUML diagram. */
    SVG_IMAGE,

    /** An inline `<svg>`, e.g. a Mermaid diagram; its labels can be HTML. */
    DRAWING,
}

/**
 * A figure as the page shows it now: its [html], its [kind], and whether the page is [dark] (an always light page is
 * not, whatever the window's scheme). The html is one `<img>` with nothing but its source, or for a
 * [FigureKind.DRAWING] one `<svg>` in a `<div>`, which carry the text styles of the page and those of each label (in a
 * `<style>` in the `<svg>`), so that on any page with `preview.css` it lays out as here, without the stylesheets of the
 * document.
 */
internal class FigureContent(
    val html: String,
    val kind: FigureKind,
    val dark: Boolean,
)
