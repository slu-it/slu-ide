package dev.sluide.previews.preview

import org.jsoup.nodes.Element
import org.springframework.stereotype.Component

/**
 * A code fence of a Markdown page: its [language] after `fenceLanguage` (lower case), its [code], its opening [line] as
 * the page's `data-line` gives it (0-based, for scroll sync), the 1-based line of its first content line in the text
 * ([firstContentLine], to shift error lines by), and what an error's line is called ([label]: "Line"; in a notebook
 * "Cell 3, line" in a Markdown cell, "Cell 3 output, line" in a Markdown output). In a notebook the lines are the
 * cell's or the output's.
 */
data class FenceBlock(
    val language: String,
    val code: String,
    val line: Int,
    val firstContentLine: Int,
    val label: String,
)

/**
 * Draws the code fences of some [languages] in Markdown pages (Mermaid, PlantUML) instead of showing them as
 * highlighted code; a Spring bean, found by [FenceRenderers]. One [session] per view.
 */
interface FenceRenderer {
    /** The fence languages drawn, lower case as `fenceLanguage` gives them. */
    val languages: Set<String>

    /** Whether [block] is drawn; if not, it is highlighted code (a blank PlantUML fence). */
    fun draws(block: FenceBlock): Boolean = true

    /**
     * The session of one view, created when the view gets its preview (FX thread): [rerender] builds the view's page
     * again, [runLater] goes back to the FX thread. An HTML export makes a session of its own off the FX thread, for
     * [FenceSession.drawAll] only; it never calls back.
     */
    fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): FenceSession
}

/**
 * The fences of one view's pages, drawn by one [FenceRenderer]. While a page is built, each of its fences gets a
 * [placeholder]; after the page is sanitised, [insert] (preview) or [drawAll] (export) replaces them. [close] is called
 * when the view is disposed: results that come later are dropped, and no rerender follows.
 */
interface FenceSession : AutoCloseable {
    /** The HTML written for [block] while the page is built; it must pass the sanitiser's safelist. */
    fun placeholder(block: FenceBlock): String

    /**
     * Replaces the placeholders written since the previous page in [page], the sanitised page, by what is drawn so
     * far; the rest is drawn in the background, and the view renders again when a drawing arrives that its page asked
     * for. Returns lines for the user about what could not be drawn.
     */
    fun insert(page: Element): List<String>

    /** What a page with a block of this renderer loads (scripts, stylesheets and the calls that start them). */
    fun assets(): List<PageAsset>

    /**
     * For an export: replaces the placeholders in [page], the sanitised page, by drawings in the light and the dark
     * variant, waiting until all are drawn (never on the FX thread). Returns lines for the user about what could not be
     * drawn.
     */
    fun drawAll(page: Element): List<String>
}

/**
 * A stylesheet or script a page loads: the classpath [resource] (absolute), and for a script the call that starts it
 * ([init]), made after all scripts.
 */
data class PageAsset(
    val resource: String,
    val kind: Kind,
    val init: String? = null,
) {
    enum class Kind { STYLE, SCRIPT }
}

/**
 * All [FenceRenderer]s by fence language; a language two renderers draw fails the construction. Pages that draw fences
 * take a view's [sessions].
 */
@Component
class FenceRenderers(
    private val renderers: List<FenceRenderer>,
) {
    private val byLanguage: Map<String, FenceRenderer> =
        buildMap {
            for (renderer in renderers) {
                for (language in renderer.languages) {
                    put(language, renderer)?.let {
                        error(
                            "fence language \"$language\" of both ${it.javaClass.name} and ${renderer.javaClass.name}",
                        )
                    }
                }
            }
        }

    /** The renderer of fences in [language] (lower case, as `fenceLanguage` gives it), or `null`: highlighted code. */
    fun forLanguage(language: String): FenceRenderer? = byLanguage[language]

    /** A session of each renderer for one view; see [FenceRenderer.session]. */
    fun sessions(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): FenceSessions = FenceSessions(this, renderers.associateWith { it.session(rerender, runLater) })
}

/**
 * One view's [FenceSession]s, one per renderer of [renderers]. They remember which of them wrote a placeholder for the
 * page being built, so that the page loads only their [assets].
 */
class FenceSessions internal constructor(
    private val renderers: FenceRenderers,
    private val sessions: Map<FenceRenderer, FenceSession>,
) : AutoCloseable {
    /** The sessions that wrote a placeholder since the last page was finished ([insert], [drawAll]). */
    private val building = mutableSetOf<FenceSession>()

    /** The sessions that wrote a placeholder for the last finished page. */
    private var finished: Set<FenceSession> = emptySet()

    /** The session that draws [block], or `null` if it is highlighted code; the page being built then needs its assets. */
    fun sessionFor(block: FenceBlock): FenceSession? {
        val renderer = renderers.forLanguage(block.language)?.takeIf { it.draws(block) } ?: return null
        return sessions.getValue(renderer).also { building += it }
    }

    /** [FenceSession.insert] of every session, their problems in order; finishes the page. */
    fun insert(page: Element): List<String> = finish { sessions.values.flatMap { it.insert(page) } }

    /** [FenceSession.drawAll] of every session, their problems in order; finishes the page. */
    fun drawAll(page: Element): List<String> = finish { sessions.values.flatMap { it.drawAll(page) } }

    /** What the last finished page loads: the [FenceSession.assets] of the sessions that wrote a placeholder for it. */
    fun assets(): List<PageAsset> = sessions.values.filter { it in finished }.flatMap { it.assets() }

    private fun finish(work: () -> List<String>): List<String> {
        finished = building.toSet()
        building.clear()
        return work()
    }

    /** Closes every session, also after one failed: the first failure is thrown, later ones are suppressed in it. */
    override fun close() {
        var failure: Exception? = null
        for (session in sessions.values) {
            try {
                session.close()
            } catch (e: Exception) {
                failure?.addSuppressed(e) ?: run { failure = e }
            }
        }
        failure?.let { throw it }
    }
}
