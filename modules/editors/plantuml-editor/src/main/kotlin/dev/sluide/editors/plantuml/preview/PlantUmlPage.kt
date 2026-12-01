package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.preview.PreviewPage
import org.jsoup.nodes.Element

/**
 * The page of a PlantUML file ([PlantUmlPreview]): the previews' stylesheet and script and PlantUML's stylesheet
 * ([PlantUmlAssets]). On the body, `plantuml-file` and `zoomable` give the stack of diagrams ([PlantUmlHtml.diagrams])
 * the zoom as one (`sluide.setZoom`, [dev.sluide.editors.preview.ZoomControls]), which its `data-zoom-…` attributes
 * describe for `preview.js`: its images sized as one stack, fitted into the room the page leaves or at a fixed scale, a
 * click on a diagram switching between fitted and 100%; the page scrolls, not the stack.
 */
internal object PlantUmlPage {
    /** The page with [content] (none: an empty page) in the light or [dark] colours. */
    fun render(
        content: Element?,
        dark: Boolean,
    ): String {
        val body =
            Element("body")
                .addClass("plantuml-file")
                .addClass("zoomable")
                .attr("data-zoom-target", ".plantuml-diagrams")
                .attr("data-zoom-parts", "img")
                .attr("data-zoom-click", ".plantuml-diagrams img")
                .attr("data-zoom-fit", "room")
        if (content != null) body.appendChild(content)
        return PreviewPage.render(body, dark, PlantUmlAssets.all)
    }
}
