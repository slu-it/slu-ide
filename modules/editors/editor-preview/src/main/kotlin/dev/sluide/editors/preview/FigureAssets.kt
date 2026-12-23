package dev.sluide.editors.preview

/**
 * What a page whose images and diagrams can be maximized loads (ADR 0219): the look of the
 * Maximize icon and the script that shows it on the figure under the pointer and answers what figures the page has
 * (`figures.js`). A block that is drawn into (a diagram) describes itself to the script by its attributes
 * `data-figure` and `data-figure-failed`; every other `<img>` is a figure without any.
 */
object FigureAssets {
    val STYLE = PageAsset("/dev/sluide/editors/preview/figures.css", PageAsset.Kind.STYLE)

    val SCRIPT = PageAsset("/dev/sluide/editors/preview/figures.js", PageAsset.Kind.SCRIPT)

    /** In the order a page loads them. */
    val all = listOf(STYLE, SCRIPT)
}
