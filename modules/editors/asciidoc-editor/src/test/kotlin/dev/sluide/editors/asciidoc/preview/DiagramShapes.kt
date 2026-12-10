package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.PageAsset
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Element

/**
 * Fence renderers for `mermaid` and `plantuml` whose sessions draw as the real ones do (read from `MermaidFences` and
 * `PlantUmlFences`/`PlantUmlHtml` on 2026-12-10): a Mermaid block is a `pre.mermaid` that `drawAll` replaces by
 * `div.diagram > div.diagram-light + div.diagram-dark` holding SVG; a PlantUML block is a placeholder `div` replaced by
 * `div.plantuml > div.plantuml-diagrams > div.plantuml-diagram > img.plantuml-light + img.plantuml-dark` (`data:` URIs).
 */
internal fun diagramShapes(): FenceRenderers =
    FenceRenderers(
        listOf(
            shaped("mermaid") { code -> Element("pre").addClass("mermaid").attr("data-source", code).text(code) },
            shaped("plantuml") { code -> Element("div").addClass("shape-plantuml").attr("data-source", code) },
        ),
    )

private fun shaped(
    language: String,
    placeholder: (String) -> Element,
): FenceRenderer =
    object : FenceRenderer {
        override val languages = setOf(language)

        override fun session(
            rerender: () -> Unit,
            runLater: (Runnable) -> Unit,
        ) = object : FenceSession {
            override fun placeholder(block: FenceBlock) = placeholder(block.code).outerHtml()

            override fun insert(page: Element) = emptyList<String>()

            override fun drawAll(page: Element): List<String> {
                for (block in page.select("pre.mermaid, div.shape-plantuml")) {
                    val svg = "<svg width=\"40\" height=\"20\"><text>${block.attr("data-source").trim()}</text></svg>"
                    block.replaceWith(if (block.hasClass("mermaid")) mermaid(svg) else plantuml())
                }
                return emptyList()
            }

            override fun assets() = emptyList<PageAsset>()

            override fun close() {}
        }
    }

private fun mermaid(svg: String): Element {
    val diagram = Element("div").addClass("diagram")
    diagram.appendElement("div").addClass("diagram-light").appendChild(DataNode(svg))
    diagram.appendElement("div").addClass("diagram-dark").appendChild(DataNode(svg))
    return diagram
}

private fun plantuml(): Element {
    val plantuml = Element("div").addClass("plantuml")
    val diagram =
        plantuml
            .appendElement("div")
            .addClass("plantuml-diagrams")
            .appendElement("div")
            .addClass("plantuml-diagram")
    for (variant in listOf("plantuml-light", "plantuml-dark")) {
        diagram
            .appendElement("img")
            .addClass(variant)
            .attr("alt", "")
            .attr("src", "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=")
    }
    return plantuml
}
