package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.preview.PageAsset

/**
 * What a page with PlantUML diagrams loads ([PlantUmlFences], [PlantUmlPage]): the stylesheet that shows each diagram in
 * the variant of the colour scheme and lays out their stack and error boxes. No script: a theme change draws nothing,
 * and the zoom of a PlantUML file's page is the previews' own ([PlantUmlPage]).
 */
internal object PlantUmlAssets {
    val STYLE = PageAsset("/dev/sluide/editors/plantuml/preview/plantuml.css", PageAsset.Kind.STYLE)

    val all = listOf(STYLE)
}
