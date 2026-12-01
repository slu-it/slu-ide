package dev.sluide.previews.markdown

import dev.sluide.editors.preview.runOffscreen
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration

private val mapper: JsonMapper = JsonMapper.builder().build()

/**
 * A diagram drawn for an export: its SVG in Mermaid's default and dark theme, or the [error]. The error is Mermaid's,
 * unless the drawing [failed] (timed out, for example).
 */
internal class DrawnDiagram(
    val light: String?,
    val dark: String?,
    val error: String?,
    val failed: Boolean = false,
)

/** Draws diagrams for an export; blocking, never on the FX thread. */
internal fun interface DiagramDrawer {
    /** The drawings of the Mermaid [diagrams], one for each, in order. */
    fun draw(diagrams: List<String>): List<DrawnDiagram>
}

/**
 * Draws with the bundled Mermaid (in `strict` security, both themes) in an offscreen page of `editor-preview`: all
 * diagrams of a call in one page, so that the ids Mermaid gives its elements stay unique (ADR 0058). The drawings come
 * in one after the other; what is not done within [timeout] fails with "Timed out".
 */
internal class WebViewDiagramDrawer(
    private val timeout: Duration = Duration.ofSeconds(60),
) : DiagramDrawer {
    override fun draw(diagrams: List<String>): List<DrawnDiagram> {
        if (diagrams.isEmpty()) return emptyList()
        val run =
            runOffscreen(
                listOf(MermaidAssets.LIBRARY),
                DRIVER,
                mapper.writeValueAsString(diagrams),
                timeout,
                "${diagrams.size} diagrams for an export",
            )
        return drawnDiagrams(diagrams.size, run.messages.mapNotNull(::drawnDiagram), run.failure)
    }

    private companion object {
        // Draws each diagram of the input in both themes, or with Mermaid's error, and emits the result as JSON.
        const val DRIVER =
            """
async function sluideOffscreenRun() {
    var diagrams = JSON.parse(sluideOffscreen.input());
    for (var i = 0; i < diagrams.length; i++) {
        var drawn = { light: null, dark: null, error: null };
        var themes = [['light', 'default'], ['dark', 'dark']];
        for (var t = 0; t < themes.length && drawn.error === null; t++) {
            var id = 'sluide-export-' + i + '-' + themes[t][1];
            try {
                mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: themes[t][1] });
                drawn[themes[t][0]] = (await mermaid.render(id, diagrams[i])).svg;
            } catch (error) {
                drawn = { light: null, dark: null, error: String((error && error.message) || error) };
            }
            // Mermaid leaves its drawing area behind after an error.
            var area = document.getElementById('d' + id);
            if (area) area.remove();
        }
        sluideOffscreen.emit(JSON.stringify(drawn));
    }
}
"""
    }
}

/** The [count] drawings from what came in: the first of the [drawn] ones; the missing ones failed with [failure]. */
internal fun drawnDiagrams(
    count: Int,
    drawn: List<DrawnDiagram>,
    failure: String?,
): List<DrawnDiagram> =
    List(count) { drawn.getOrNull(it) ?: DrawnDiagram(null, null, failure ?: "Not drawn", failed = true) }

/** The drawing the driver emitted as [json]; `null` if it is not JSON. */
internal fun drawnDiagram(json: String): DrawnDiagram? {
    val tree =
        try {
            mapper.readTree(json)
        } catch (_: JacksonException) {
            return null
        }
    return DrawnDiagram(tree.path("light").string(), tree.path("dark").string(), tree.path("error").string())
}

private fun JsonNode.string(): String? = if (isString) asString() else null
