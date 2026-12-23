package dev.sluide.editors.preview

import javafx.animation.PauseTransition
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import java.time.Duration
import javafx.util.Duration as FxDuration

/**
 * The figures that previous and next go through from the one at [index] of [figures]: the drawn ones and itself,
 * whatever its state, in document order.
 */
internal class FigureSteps(
    figures: List<PageFigure>,
    index: Int,
) {
    private val indices = figures.indices.filter { it == index || figures[it].state == FigureState.DRAWN }

    /** The place of the figure at the index, from 1. */
    val number = indices.indexOf(index) + 1

    val count get() = indices.size

    /** The index of the figure [by] places further, or `null` beyond the ends. */
    fun target(by: Int): Int? = indices.getOrNull(number - 1 + by)
}

/** What the maximized view does after its document changed ([followed]). */
internal sealed interface FigureChange {
    /** The figure is gone: the view closes. */
    data object Gone : FigureChange

    /** The figure is drawn, at [index] now: the view shows what the page has there, if that is something else. */
    data class Drawn(
        val index: Int,
    ) : FigureChange

    /**
     * The figure is at [index] now, but there is nothing to show: the view keeps what it shows, and says so if the
     * figure [failed].
     */
    data class Kept(
        val index: Int,
        val failed: Boolean,
    ) : FigureChange
}

/** What became of the figure at [index] of [old] now that the document has the figures [new]. */
internal fun followed(
    old: List<PageFigure>,
    index: Int,
    new: List<PageFigure>,
): FigureChange {
    val now = followFigure(old, index, new) ?: return FigureChange.Gone
    return when (new[now].state) {
        FigureState.DRAWN -> FigureChange.Drawn(now)
        FigureState.FAILED -> FigureChange.Kept(now, failed = true)
        else -> FigureChange.Kept(now, failed = false)
    }
}

/** Whether this shows the same as [other]. */
internal fun FigureContent.sameAs(other: FigureContent?): Boolean =
    other != null && html == other.html && kind == other.kind && dark == other.dark

/**
 * The maximized figure of a preview (ADR 0219): a [FigureView] over the web view of the [document] in [pages], from
 * [maximize] until [close]. It follows the figure through every change of the document ([refresh]) and closes when that
 * is gone. [isLoaded] says whether the document's page is there to be asked, [openLink] opens the links of a drawing,
 * and without [copies] a figure cannot be copied. The changes of the document, which can come many at once (a resize,
 * images that load), are gathered for [gathering] before the view follows them. Everything runs on the FX thread.
 */
internal class FigureLink(
    private val document: WebView,
    private val pages: StackPane,
    private val isLoaded: () -> Boolean,
    private val openLink: (String) -> Unit,
    private val copies: Boolean,
    gathering: Duration,
) {
    /** The open view, `null` while none is. */
    var view: FigureView? = null
        private set

    /** The document's figures as last asked for, and which of them the view shows; none while it is closed. */
    var figures = emptyList<PageFigure>()
        private set
    private var index = 0

    private val openWrapper = ReadOnlyBooleanWrapper(this, "open", false)

    /** Whether a figure is maximized. */
    val open: ReadOnlyBooleanProperty = openWrapper.readOnlyProperty

    /** The web view that shows the preview now: the maximized figure's, else the document's. */
    val shownPage: WebView get() = view?.webView ?: document

    private val pause =
        PauseTransition(FxDuration.millis(gathering.toMillis().toDouble())).apply { setOnFinished { follow() } }

    /** Shows the figure at [index] of the page's list, which is valid only during the call; nothing if it is not drawn. */
    fun maximize(index: Int) {
        if (!isLoaded()) return
        val content = document.engine.figure(index) ?: return
        val view = view ?: open(content)
        view.show(content)
        view.kept = false
        at(document.engine.figures(), index)
        view.focus()
    }

    /** The new view for [content], over the document and under what is over that. */
    private fun open(content: FigureContent): FigureView =
        FigureView(content.dark, copies, openLink, ::step, ::close).also {
            view = it
            pages.children.add(pages.children.indexOf(document) + 1, it.node)
            // Nothing in the covered page may have the focus: its keys would zoom and scroll it, and not close the view.
            document.isFocusTraversable = false
            openWrapper.set(true)
        }

    /** The view shows the figure at [index] of [figures]. */
    private fun at(
        figures: List<PageFigure>,
        index: Int,
    ) {
        this.figures = figures
        this.index = index
        val steps = FigureSteps(figures, index)
        view?.place(steps.number, steps.count)
    }

    /** Goes to the figure [by] places from the shown one, wherever that is now: the page may have changed since. */
    private fun step(by: Int) {
        if (!isLoaded()) return
        val now = document.engine.figures()
        val shown = followFigure(figures, index, now) ?: return close()
        maximize(FigureSteps(now, shown).target(by) ?: return)
    }

    /** Has the view, if one is open, follow the document, which may have changed: soon, once for all calls until then. */
    fun refresh() = pause.playFromStart()

    private fun follow() {
        val view = view ?: return
        // A page that is still loading says when it is done.
        if (!isLoaded()) return
        val now = document.engine.figures()
        when (val change = followed(figures, index, now)) {
            is FigureChange.Gone -> {
                close()
            }

            is FigureChange.Drawn -> {
                // Asked for every time: a diagram is drawn anew without a change of its state (Mermaid's, in new colours).
                val content = document.engine.figure(change.index)
                if (content != null && !content.sameAs(view.content)) view.show(content, keepZoom = true)
                view.kept = false
                at(now, change.index)
            }

            is FigureChange.Kept -> {
                if (change.failed) view.kept = true
                at(now, change.index)
            }
        }
    }

    /** Closes the view; the focus goes to the document if the view had it. */
    fun close() {
        val view = view ?: return
        this.view = null
        figures = emptyList()
        document.isFocusTraversable = true
        if (view.hasFocus()) document.requestFocus()
        pages.children -= view.node
        view.close()
        openWrapper.set(false)
    }

    /** Closes the view as [close] does, and ends a copy that runs. */
    fun wipe() {
        view?.copy?.dispose()
        close()
    }
}
