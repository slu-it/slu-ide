package dev.sluide.previews.markdown

import dev.sluide.previews.preview.PageAsset

/**
 * What a Markdown page with math ([MarkdownMath], `.math`) loads: the math stylesheet, KaTeX (bundled in
 * `markdown/vendor/katex`, versions in its `README.md`; its stylesheet gets its woff fonts inlined) and the script that
 * typesets the page's math (`math.js`, `sluide.renderMath`).
 */
internal object MathAssets {
    val STYLE = PageAsset("/dev/sluide/previews/markdown/math.css", PageAsset.Kind.STYLE)

    val KATEX_STYLE = PageAsset("/dev/sluide/previews/markdown/vendor/katex/katex.min.css", PageAsset.Kind.STYLE)

    val KATEX = PageAsset("/dev/sluide/previews/markdown/vendor/katex/katex.min.js", PageAsset.Kind.SCRIPT)

    val SCRIPT = PageAsset("/dev/sluide/previews/markdown/math.js", PageAsset.Kind.SCRIPT, "sluide.renderMath();")

    /** In the order a page loads them. */
    val all = listOf(STYLE, KATEX_STYLE, KATEX, SCRIPT)
}
