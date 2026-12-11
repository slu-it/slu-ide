package dev.sluide.ebooks.view

import dev.sluide.editors.preview.loadPage
import javafx.application.Platform
import netscape.javascript.JSObject

/*
 * What EpubFileView does to load the book and to build its pages: reading the book, showing a chapter's page and
 * building the page again in the other style. Extension functions of the view, which keeps the state they work on.
 */

/** Reads and builds the book; [target] is where to scroll afterwards, else the saved position (first open). */
internal fun EpubFileView.startLoad(
    target: Int?,
    firstOpen: Boolean,
    chapter: Int? = null,
) {
    val id = ++loadGeneration
    loadPending = true
    val ownStyle = toolbar.bookStyle.isSelected
    val isDark = dark
    val file = location.file
    loadExecutor.execute {
        val result = loading.load(file, ownStyle, isDark)
        val saved =
            if (result is BookLoad.Ready && target == null) position.read(result.loaded.page.text.length) else null
        Platform.runLater {
            if (id == loadGeneration && !disposed) {
                loadPending = false
                val at = target ?: saved?.offset
                loadedResult(result, at, saved?.chapter ?: chapter, saved != null, firstOpen, ownStyle)
                // The style was toggled while the book was loading: build the page again in the new one.
                if (result is BookLoad.Ready && toolbar.bookStyle.isSelected != ownStyle) restyle()
            }
        }
    }
}

internal fun EpubFileView.loadedResult(
    result: BookLoad,
    target: Int?,
    targetChapter: Int?,
    fromSaved: Boolean,
    firstOpen: Boolean,
    ownStyle: Boolean,
) {
    when (result) {
        is BookLoad.Notice -> {
            // A book that cannot be read again stays as it is shown; only a first open has nothing to show.
            if (loaded != null && !firstOpen) return
            loaded = null
            shown = null
            pageReady = false
            reader.isVisible = false
            showOverlay(result.text)
        }

        is BookLoad.Ready -> {
            val book = result.loaded
            // Builds of the old book that are still on their way must not land over this one.
            pageGeneration++
            restyleAt = null
            loaded = book
            reader.isVisible = true
            contentsPanel.show(contentsItems(book.page))
            toolbar.showChapterButtons(book.chapterMode)
            if (firstOpen && book.book.fixedLayout) noticeBar.show("Fixed-layout book, shown as flowing text.")
            val start = target ?: 0
            if (fromSaved) named.markSentence(start)
            if (target != null) setPosition(start, save = false, chapter = targetChapter)
            val first = result.first
            if (first != null) {
                display(first, target, ownStyle)
            } else {
                val opening = if (target == null) 0 else targetChapter // opens on the first, maybe a cover
                showChapter(chapterFor(book.page.chapters, start, opening), target, save = false)
            }
        }
    }
}

internal fun EpubFileView.display(
    next: ShownPage,
    reveal: Int?,
    ownStyle: Boolean,
) {
    shown = next
    shownOwnStyle = ownStyle
    pageReady = false
    pendingReveal = reveal
    pageNotice.hide()
    updateChapterButtons()
    engine.loadPage(next.html)
}

internal fun EpubFileView.onLoaded() {
    val page = shown ?: return
    if (disposed || pageReady) return
    (engine.executeScript("window") as JSObject).setMember(PageBridge.MEMBER, bridge)
    pageReady = true
    overlay.isVisible = false
    applyDark()
    named.applyAll()
    val reveal = pendingReveal
    pendingReveal = null
    if (reveal != null) {
        textMarks.scrollToTop(page.toLocal(reveal))
        setPosition(reveal, save = false, chapter = page.chapter)
    } else if (page.chapter != null) {
        val start =
            loaded
                ?.page
                ?.chapters
                ?.getOrNull(page.chapter)
                ?.start ?: 0
        setPosition(start, save = false, chapter = page.chapter)
    } else {
        recompute(follow = true, save = false)
    }
    onPageLoaded.toList().forEach { it() }
}

/** Builds the page of chapter [index] (large books) and shows it, scrolling to [reveal] if given. */
internal fun EpubFileView.showChapter(
    index: Int,
    reveal: Int? = null,
    save: Boolean = true,
) {
    val book = loaded ?: return
    if (index !in book.page.chapters.indices) return
    val id = ++pageGeneration
    requested = index
    restyleAt = null
    val ownStyle = toolbar.bookStyle.isSelected
    val isDark = dark
    loadExecutor.execute {
        val next = renderSafely { config.render(loading, book, index, ownStyle, isDark) }
        Platform.runLater { if (id == pageGeneration && !disposed) shownOrFailed(next, reveal, ownStyle) }
    }
    if (reveal == null) setPosition(book.page.chapters[index].start, save = save, chapter = index)
}

/** Shows a built page; a failed one keeps the shown page, else the notice takes its place (Contents stay usable). */
internal fun EpubFileView.shownOrFailed(
    rendered: Rendered,
    reveal: Int?,
    ownStyle: Boolean,
) {
    when (rendered) {
        is Rendered.Page -> {
            display(rendered.page, reveal, ownStyle)
        }

        is Rendered.Failed -> {
            if (shown == null) {
                pageNotice.show(rendered.notice)
                overlay.isVisible = false
                return updateChapterButtons()
            }
            noticeBar.show(rendered.notice)
            syncingStyle = true
            toolbar.bookStyle.isSelected = shownOwnStyle
            syncingStyle = false
            recompute(follow = true)
        }
    }
}

internal fun EpubFileView.updateChapterButtons() {
    val chapters = loaded?.page?.chapters.orEmpty()
    current = shown?.chapter ?: requested ?: 0
    toolbar.previous.isDisable = current <= 0
    toolbar.next.isDisable = current >= chapters.size - 1
}

/**
 * The Book Style toggle: builds the page again in the other style, keeping the top of the view. A jump made while
 * it builds wins ([restyleAt]); a book still loading is built in the right style when it arrives.
 */
internal fun EpubFileView.restyle() {
    val book = loaded ?: return
    if (loadPending) return
    restyleAt = (if (pageReady) topWhole() else null) ?: readingPosition
    val id = ++pageGeneration
    val ownStyle = toolbar.bookStyle.isSelected
    val isDark = dark
    val chapter = shown?.chapter ?: requested
    loadExecutor.execute {
        val next = renderSafely { config.render(loading, book, chapter, ownStyle, isDark) }
        Platform.runLater {
            if (id == pageGeneration && !disposed) {
                val at = restyleAt ?: readingPosition
                restyleAt = null
                shownOrFailed(next, at, ownStyle)
            }
        }
    }
}
