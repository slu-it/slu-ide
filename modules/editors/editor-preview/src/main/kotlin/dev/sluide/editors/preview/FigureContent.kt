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
 * A figure as the page shows it now: its [html], one `<img>` with nothing but its source or one `<svg>`, its [kind],
 * and whether the page is [dark] (an always light page is not, whatever the window's scheme).
 */
internal class FigureContent(
    val html: String,
    val kind: FigureKind,
    val dark: Boolean,
)
