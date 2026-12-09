package dev.sluide.editors.asciidoc.engine

import org.jsoup.Jsoup

/**
 * The step after Asciidoctor (ADR 0210), on the converting thread: the line roles of [LineMarker] become
 * `data-line` attributes, the document title's `<h1>` gets the title's line, and table column widths move from
 * `style` (which the preview's sanitiser drops) to `width`.
 */
internal object PostPass {
    fun apply(
        html: String,
        titleLine: Int?,
    ): String {
        val document = Jsoup.parseBodyFragment(html)
        document.outputSettings().prettyPrint(false)
        val body = document.body()
        for (element in body.select("[class~=(^|\\s)${LineMarker.ROLE_PREFIX}\\d+(\\s|$)]")) {
            val roles = element.classNames().filter(LINE_ROLE::matches)
            element.attr("data-line", roles.last().removePrefix(LineMarker.ROLE_PREFIX))
            // jsoup drops the class attribute with its last class.
            roles.forEach(element::removeClass)
        }
        if (titleLine != null) {
            body
                .children()
                .firstOrNull()
                ?.takeIf { it.normalName() == "h1" }
                ?.attr("data-line", titleLine.toString())
        }
        for (column in body.select("col[style]")) {
            val width = COLUMN_WIDTH.find(column.attr("style")) ?: continue
            column.attr("width", width.groupValues[1])
            column.removeAttr("style")
        }
        return body.html()
    }

    private val LINE_ROLE = Regex("${LineMarker.ROLE_PREFIX}\\d+")
    private val COLUMN_WIDTH = Regex("""width:\s*([0-9.]+%)""")
}
