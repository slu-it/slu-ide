package dev.sluide.editors.preview

import javafx.scene.web.WebEngine
import netscape.javascript.JSException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import kotlin.math.abs

/**
 * What a page shows of a [PageFigure]; a figure that is not rendered is [HIDDEN] whatever else applies, one that is not
 * loaded or failed is so whatever its size.
 */
internal enum class FigureState {
    /** Its image or drawing. */
    DRAWN,

    /** Nothing yet: a diagram being drawn, an image being loaded. */
    PENDING,

    /** Its error in its place, or no image, as it could not be loaded. */
    FAILED,

    /**
     * It is in the document but not to be seen: not rendered (in a closed `<details>`), or a plain image shown smaller
     * than 48 px in width or height.
     */
    HIDDEN,
}

/**
 * An image or diagram of a page (ADR 0219) in its [state]. The [id] stands for its source (a hash of the image's `src`
 * or of the diagram's text), not for its place: two figures of one source have the same.
 */
internal data class PageFigure(
    val id: String,
    val state: FigureState,
)

/**
 * The figures of the page in document order (`sluide.figures.list`, `figures.js`): every one in the document, also
 * those not to be seen. Their indices are valid only within the FX turn that asked, as the page changes on its own
 * between turns. None for a page without the script, or one that answers something else. FX thread.
 */
internal fun WebEngine.figures(): List<PageFigure> = parseFigures(ask("list()"))

/** What the figure at [index] of [figures] shows, or `null` if there is none or it is not drawn. FX thread. */
internal fun WebEngine.figure(index: Int): FigureContent? = parseFigure(ask("content($index)"))

/** The answer of the page's `sluide.figures` to [call], or `null`. */
private fun WebEngine.ask(call: String): Any? =
    // A page of the user's own (HTML) may define `window.sluide` as it likes.
    try {
        executeScript("window.sluide && window.sluide.figures ? window.sluide.figures.$call : null")
    } catch (_: JSException) {
        null
    }

private val MAPPER = JsonMapper()

private val STATES =
    mapOf(
        "drawn" to FigureState.DRAWN,
        "pending" to FigureState.PENDING,
        "failed" to FigureState.FAILED,
        "hidden" to FigureState.HIDDEN,
    )

private val KINDS =
    mapOf("bitmap" to FigureKind.BITMAP, "svg" to FigureKind.SVG_IMAGE, "drawing" to FigureKind.DRAWING)

/**
 * The figures in the page's answer [json]; none if any entry is something else, as the indices of the others would then
 * be wrong.
 */
internal fun parseFigures(json: Any?): List<PageFigure> {
    val node = parse(json)?.takeIf { it.isArray } ?: return emptyList()
    return node.toList().map { entry ->
        val id = entry.string("id") ?: return emptyList()
        val state = STATES[entry.string("state")] ?: return emptyList()
        PageFigure(id, state)
    }
}

/** The figure's content in the page's answer [json], or `null` if the page gave none or something else. */
internal fun parseFigure(json: Any?): FigureContent? {
    val node = parse(json) ?: return null
    val html = node.string("html") ?: return null
    val kind = KINDS[node.string("kind")] ?: return null
    val dark = node.get("dark")?.takeIf { it.isBoolean } ?: return null
    return FigureContent(html, kind, dark.booleanValue())
}

private fun parse(json: Any?): JsonNode? =
    try {
        (json as? String)?.let { MAPPER.readTree(it) }
    } catch (_: JacksonException) {
        null
    }

/** The text member [name], or `null`. */
private fun JsonNode.string(name: String): String? = get(name)?.takeIf { it.isString }?.stringValue()

/**
 * Where the figure at [index] of [old] is in [new], the figures after an update of the page. An id alone does not tell:
 * a copied diagram has its original's, and all images without a source have the same. So what changed counts first, the
 * middle that is left without the figures that are the same at the start and at the end of both lists:
 * 1. A figure in the unchanged start or end stays that figure.
 * 2. One in the changed middle is the one of the same source there, the nearest to [index] (the lower of two as near).
 * 3. If there is none it was edited: it is the one at the same place in the changed middle.
 * 4. If the middle has no such place it was removed: it is the nearest of the same source anywhere, else `null`.
 *
 * A figure edited in the same update that inserts one before it is therefore taken for its predecessor.
 */
internal fun followFigure(
    old: List<PageFigure>,
    index: Int,
    new: List<PageFigure>,
): Int? {
    val id = (old.getOrNull(index) ?: return null).id
    val start = old.zip(new).takeWhile { (before, after) -> before.id == after.id }.size
    val end =
        old
            .drop(start)
            .asReversed()
            .zip(new.drop(start).asReversed())
            .takeWhile { (before, after) -> before.id == after.id }
            .size
    val middle = start until new.size - end

    fun nearest(places: IntRange) = places.filter { new[it].id == id }.minByOrNull { abs(it - index) }
    return when {
        index < start -> index
        index >= old.size - end -> index + new.size - old.size
        else -> nearest(middle) ?: index.takeIf { it <= middle.last } ?: nearest(new.indices)
    }
}
