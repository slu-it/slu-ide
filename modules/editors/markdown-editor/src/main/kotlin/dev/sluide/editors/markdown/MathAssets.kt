package dev.sluide.editors.markdown

import dev.sluide.editors.preview.PageAsset

/**
 * What a Markdown page with math ([MarkdownMath], `.math`) loads: the math stylesheet, KaTeX (bundled in
 * `markdown/vendor/katex`, versions in its `README.md`; its stylesheet gets its woff fonts inlined) and the script that
 * typesets the page's math (`math.js`, `sluide.renderMath`).
 */
internal object MathAssets {
    val STYLE = PageAsset("/dev/sluide/editors/markdown/math.css", PageAsset.Kind.STYLE)

    val KATEX_STYLE = PageAsset("/dev/sluide/editors/markdown/vendor/katex/katex.min.css", PageAsset.Kind.STYLE)

    val KATEX = PageAsset("/dev/sluide/editors/markdown/vendor/katex/katex.min.js", PageAsset.Kind.SCRIPT)

    val SCRIPT = PageAsset("/dev/sluide/editors/markdown/math.js", PageAsset.Kind.SCRIPT, "sluide.renderMath();")

    /** In the order a page loads them. */
    val all = listOf(STYLE, KATEX_STYLE, KATEX, SCRIPT)
}
