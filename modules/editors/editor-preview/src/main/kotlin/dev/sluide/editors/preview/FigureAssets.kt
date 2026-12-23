package dev.sluide.editors.preview

/**
 * What a page whose images and diagrams can be maximized loads (ADR 0219): the look of the
 * Maximize icon and the script that shows it on the figure under the pointer and answers what figures the page has
 * (`figures.js`). A block that is drawn into (a diagram) describes itself to the script by its attributes
 * `data-figure` (the selector of its drawing) and, if it has them, `data-figure-failed` (that of its error) and
 * `data-source` (what identifies it, such as its source text); every other `<img>` is a figure without any.
 */
object FigureAssets {
    val STYLE = PageAsset("/dev/sluide/editors/preview/figures.css", PageAsset.Kind.STYLE)

    val SCRIPT = PageAsset("/dev/sluide/editors/preview/figures.js", PageAsset.Kind.SCRIPT)

    /** In the order a page loads them. */
    val all = listOf(STYLE, SCRIPT)
}
