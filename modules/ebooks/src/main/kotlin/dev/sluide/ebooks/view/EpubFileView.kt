package dev.sluide.ebooks.view

import dev.sluide.ebooks.BookPage
import dev.sluide.ebooks.TocItem
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.FocusWhenShown
import dev.sluide.editors.core.ViewActivity
import dev.sluide.editors.preview.DocumentZoom
import dev.sluide.editors.preview.TextMarks
import dev.sluide.editors.preview.loadPage
import javafx.animation.Animation
import javafx.animation.PauseTransition
import javafx.application.ColorScheme
import javafx.application.Platform
import javafx.beans.property.SimpleObjectProperty
import javafx.concurrent.Worker
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.input.KeyEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.web.WebView
import javafx.util.Duration
import netscape.javascript.JSObject
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import kotlin.io.path.extension

/** The delays and the size limit of an [EpubFileView]; tests shorten them. */
internal class EpubViewConfig(
    val scrollDelay: Duration = Duration.millis(150.0),
    val largeBookChars: Int = BookLoading.LARGE_BOOK_CHARS,
    /** Builds the page of a chapter or style change; tests replace it to make it fail. */
    val render: (BookLoading, LoadedBook, Int?, Boolean, Boolean) -> ShownPage =
        { loading, book, chapter, ownStyle, dark -> loading.render(book, chapter, ownStyle, dark) },
)

/**
 * An EPUB in a tab (ADR 0165): a toolbar, the Contents panel, the book as one page in a WebView and a right pane that
 * later features fill. FX thread only. Parsing and building run on [loadExecutor] (a late result of a replaced load,
 * or after [dispose], is ignored); [position] remembers the reading position.
 *
 * The `internal` members are the hooks of Read Aloud and the search. Offsets are whole-book offsets, in chapter mode
 * too, except where a member says "local": [webView] and [marks] belong to the page that is shown, which in chapter
 * mode is one chapter with offsets starting at 0; [toLocal] and [toWhole] translate (see [ShownPage]).
 */
internal class EpubFileView(
    private val location: BookLocation,
    private val position: BookPosition,
    private val loadExecutor: ExecutorService,
    private val config: EpubViewConfig = EpubViewConfig(),
) : FileView {
    private val loading = BookLoading(PageBridge.SCRIPT, config.largeBookChars)

    /** The web view of the page that is shown: its text offsets are local to that page (see [toLocal]). */
    internal val webView = WebView().apply { isContextMenuEnabled = false }
    private val engine = webView.engine
    private val textMarks = TextMarks(engine) { webView.zoom }
    private val zoom = DocumentZoom(webView).also { it.install() }
    private val toolbar = EbookToolbar(zoom.node, zoom.compactNode)
    private val contentsPanel = ContentsPanel { item -> jumpFromContents(item) }
    private val noticeBar = NoticeBar()
    private val reader = BorderPane()
    private val overlayText = Label().apply { styleClass += "ebook-overlay-text" }
    private val overlay = StackPane(overlayText).apply { styleClass += "ebook-overlay" }
    private val root = StackPane(reader, overlay).apply { setMinSize(0.0, 0.0) }
    private val pendingFocus = FocusWhenShown()
    private val scrollTimer = PauseTransition(config.scrollDelay)

    /** Puts Read Aloud's controls in the toolbar. */
    internal fun showReadAloud(controls: Node) = toolbar.showReadAloud(controls)

    /** Puts the search's toggle in the toolbar. */
    internal fun addSearchToggle(toggle: Node) = toolbar.addSearchToggle(toggle)

    internal val rightPane = StackPane()

    /** The page and what floats over it (Back to reading), apart from the side panels. */
    private val pageNotice = PageNotice(webView)
    private val pageArea = StackPane(webView, pageNotice.label)
    private val split =
        ReaderSplit(contentsPanel.node, pageArea, rightPane, { toolbar.contents.isSelected }, { !disposed })
    internal val onPageLoaded = mutableListOf<() -> Unit>()

    /** The slot between the toolbar and the page (Read Aloud's setup notice). */
    internal val bannerSlot = VBox()

    /** Called once by [dispose], before the page is dropped. */
    internal val onDispose = mutableListOf<() -> Unit>()

    /** Whether a single click on text marks the start; Read Aloud switches it off while it reads. */
    internal var startClicks = true

    /** The tab's activity marker; Read Aloud binds it to its own. */
    override val activity = SimpleObjectProperty(ViewActivity.NONE)

    /** Called on the FX thread for genuine user scrolls only (wheel, keys, touch, scrollbar), not for jumps. */
    internal val onUserScroll = mutableListOf<() -> Unit>()

    /** Called for navigations of the user that move the page without a scroll: Contents, chapter buttons, links. */
    internal val onUserNavigate = mutableListOf<() -> Unit>()

    private var loaded: LoadedBook? = null
    private var shown: ShownPage? = null
    private var pageReady = false
    private var disposed = false

    /** Set while the Book Style toggle is put back to the style of the shown page. */
    private var syncingStyle = false

    /** Whether the shown page is built in the book's own style. */
    private var shownOwnStyle = false

    /** Counts loads of the book; a result of an older one is dropped. */
    private var loadGeneration = 0

    /** Counts builds of a page (a load, a chapter, a style change); a result of an older one is dropped. */
    private var pageGeneration = 0
    private var loadPending = false
    private var restyleAt: Int? = null
    private var dark = false
    private var current = 0
    private var requested: Int? = null // the chapter asked for last, so the failed one while nothing is shown
    private var pendingReveal: Int? = null
    private var readingPosition = 0
    private val stamp = FileStamp { location.file }

    /** Named marks (whole-book offsets, end exclusive), shown again after every load of a page. */
    private val named = NamedMarks(textMarks, { shown }, { loaded?.page }, { pageReady })

    private val bridge = PageBridge(::openLink, ::anchorFollowed, ::anchorElsewhere, ::textClicked)

    /**
     * The whole book once loaded (else null): text, skip ranges, chapters, contents and anchors, whole-book offsets.
     * Its `html` is empty; the markup is only in the shown page.
     */
    internal val page: BookPage? get() = loaded?.page.takeIf { pageReady }

    /** The whole book as soon as it is loaded, also while a page (re)loads (unlike [page]); null before. */
    internal val loadedBook: BookPage? get() = loaded?.page

    /**
     * The marks of the shown page, which takes LOCAL offsets in chapter mode (see [toLocal]); null until loaded. Its
     * `onUserScroll` belongs to the view and must not be reassigned: use the view's [onUserScroll].
     */
    internal val marks: TextMarks? get() = textMarks.takeIf { pageReady }

    override var host: FileViewHost? = null
        set(value) {
            field = value
            location.projectFolder = value?.projectFolder
        }

    override val node: Node get() = root

    init {
        root.stylesheets +=
            checkNotNull(EpubFileView::class.java.getResource("/dev/sluide/ebooks/ebook-view.css")).toExternalForm()
        buildLayout()
        wire()
        showOverlay("Loading…")
        // The host is set right after creating the view, and the saved position lives under its project folder.
        Platform.runLater { if (!disposed && loaded == null && !loadPending) startLoad(null, firstOpen = true) }
    }

    private fun buildLayout() {
        reader.top = VBox(noticeBar, toolbar.node, bannerSlot)
        reader.center = split.node
    }

    private fun wire() {
        toolbar.contents.selectedProperty().subscribe { _ -> split.sync() }
        rightPane.children.subscribe { split.sync() }
        toolbar.bookStyle.selectedProperty().subscribe { _ -> if (!syncingStyle) restyle() }
        toolbar.previous.setOnAction {
            navigated()
            showChapter(current - 1)
        }
        toolbar.next.setOnAction {
            navigated()
            showChapter(current + 1)
        }
        textMarks.onUserScroll = {
            scrollTimer.playFromStart()
            onUserScroll.toList().forEach { it() }
        }
        scrollTimer.setOnFinished { recompute(follow = true) }
        engine.loadWorker.stateProperty().subscribe { state -> if (state == Worker.State.SUCCEEDED) onLoaded() }
        engine.locationProperty().subscribe { address ->
            if (!disposed && !isOwnPage(address)) navigatedAway(address)
        }
        root
            .sceneProperty()
            .flatMap { it.preferences.colorSchemeProperty() }
            .orElse(ColorScheme.LIGHT)
            .subscribe { scheme ->
                dark = scheme == ColorScheme.DARK
                applyDark()
            }
    }

    // --- Layout ---------------------------------------------------------------------------------------------

    private fun showOverlay(text: String) {
        overlayText.text = text
        overlay.isVisible = true
    }

    // --- Loading --------------------------------------------------------------------------------------------

    /** Reads and builds the book; [target] is where to scroll afterwards, else the saved position (first open). */
    private fun startLoad(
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

    private fun loadedResult(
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

    private fun display(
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

    private fun onLoaded() {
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
    private fun showChapter(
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
    private fun shownOrFailed(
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

    private fun updateChapterButtons() {
        val chapters = loaded?.page?.chapters.orEmpty()
        current = shown?.chapter ?: requested ?: 0
        toolbar.previous.isDisable = current <= 0
        toolbar.next.isDisable = current >= chapters.size - 1
    }

    /**
     * The Book Style toggle: builds the page again in the other style, keeping the top of the view. A jump made while
     * it builds wins ([restyleAt]); a book still loading is built in the right style when it arrives.
     */
    private fun restyle() {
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

    // --- Position -------------------------------------------------------------------------------------------

    private fun topWhole(): Int? {
        val local = textMarks.topOffset() ?: return null
        return shown?.toWhole(local)
    }

    private fun recompute(
        follow: Boolean,
        save: Boolean = true,
    ) {
        if (!pageReady) return
        topWhole()?.let { setPosition(it, follow, save, shown?.chapter) }
    }

    private fun setPosition(
        offset: Int,
        follow: Boolean = true,
        save: Boolean = true,
        chapter: Int? = null,
    ) {
        val whole = loaded ?: return
        val book = whole.page
        readingPosition = offset.coerceIn(0, book.text.length)
        toolbar.progress.text = progressText(book.chapters, book.text.length, readingPosition, chapter)
        if (follow) contentsPanel.follow(readingPosition, chapter)
        if (save) position.changed(readingPosition, chapter?.takeIf { whole.chapterMode })
    }

    private fun navigated() = onUserNavigate.toList().forEach { it() }

    private fun jumpFromContents(item: TocItem) {
        navigated()
        jump(item.offset, follow = false, inChapter = item.chapter)
        webView.requestFocus()
    }

    private fun jump(
        offset: Int,
        follow: Boolean,
        inChapter: Int? = null,
    ) {
        val book = loaded ?: return
        val target = offset.coerceIn(0, book.page.text.length)
        val chapter = if (book.chapterMode) chapterFor(book.page.chapters, target, inChapter) else null
        if (restyleAt != null) restyleAt = target
        if (chapter != null && shown?.chapter != chapter) {
            showChapter(chapter, target, save = false)
        } else if (!pageReady) {
            pendingReveal = target
        } else {
            shown?.let { textMarks.scrollToTop(it.toLocal(target)) }
        }
        setPosition(target, follow, chapter = chapter)
    }

    private fun anchorFollowed() {
        navigated()
        Platform.runLater { if (!disposed) recompute(follow = true) }
    }

    /** A link to an id that the shown page does not have: the whole book knows where it is (another chapter). */
    private fun anchorElsewhere(id: String) {
        val page = loaded?.page ?: return
        val target = page.anchors[id] ?: return
        navigated()
        jump(target, follow = true, inChapter = page.anchorChapters[id])
    }

    // --- Links, clicks ----------------------------------------------------------------------------------------

    private fun openLink(href: String) {
        externalLink(href)?.let { uri -> host?.openWebPage(uri) }
    }

    /** The WebView went to another page: cancelled by showing the book again, and opened in the browser if it is a link. */
    private fun navigatedAway(address: String) {
        externalLink(address)?.let { uri -> host?.openWebPage(uri) }
        val back = shown ?: return
        val id = pageGeneration
        Platform.runLater { if (!disposed && id == pageGeneration) display(back, readingPosition, shownOwnStyle) }
    }

    private fun textClicked(local: Int) {
        if (!startClicks) return
        val whole = shown?.toWhole(local) ?: return
        named.markSentence(whole)
        named.apply(NamedMarks.START)
    }

    private fun applyDark() {
        if (pageReady) engine.executeScript("document.body.classList.toggle('dark', $dark)")
    }

    // --- Hooks ------------------------------------------------------------------------------------------------

    /** The marked start if any, else the offset at the top of the view, else 0; whole-book. */
    internal fun startOffset(): Int = named.start ?: (if (pageReady) topWhole() else null) ?: 0

    /** Scrolls to the whole-book [offset], loading its chapter if needed, and updates position, contents, progress. */
    internal fun jumpTo(offset: Int) = jump(offset, follow = true)

    /** A jump of the user (a search hit): [jumpTo], and Read Aloud stops following like for Contents or links. */
    internal fun userJumpTo(offset: Int) {
        navigated()
        jumpTo(offset)
    }

    /** Marks the sentence Read Aloud speaks, exactly its whole-book range, as the start of the next reading. */
    internal fun markStart(sentence: IntRange) = named.setStart(sentence)

    /** Whether the start mark is painted (Read Aloud hides it while it reads and moves it with the sentence). */
    internal var startMarkShown: Boolean
        get() = !named.startHidden
        set(value) {
            named.startHidden = !value
        }

    /** The local offset on the shown page of the whole-book [offset]; null if the page does not show it. */
    internal fun toLocal(offset: Int): Int? =
        if (pageReady) shown?.localOffset(loaded?.page?.chapters.orEmpty(), offset) else null

    /** The whole-book offset of the local [local] offset of the shown page (for [marks] and [webView]). */
    internal fun toWhole(local: Int): Int = shown?.toWhole(local) ?: local

    /** Marks the whole-book range `[start, end)` under [name]; in chapter mode only the part in the shown chapter. */
    internal fun markRange(
        name: String,
        start: Int,
        end: Int,
    ) {
        named.set(name, start, end)
    }

    internal fun clearMark(name: String) = named.clear(name)

    /** The reading position while speaking (whole-book); no chapter: speech is always in a chapter with text. */
    internal fun showPosition(offset: Int) = setPosition(offset)

    /** Puts [node] over the page, below the loading text; the caller sets alignment and margin. */
    internal fun addPageOverlay(node: Node) = pageArea.children.add(node)

    /** Adds a filter for the key events of the whole view; [handler] returns true to consume the event. */
    internal fun addKeyFilter(handler: (KeyEvent) -> Boolean) {
        root.addEventFilter(KeyEvent.ANY) { event -> if (handler(event)) event.consume() }
    }

    // --- FileView ---------------------------------------------------------------------------------------------

    /** For tests: the Contents panel, the toolbar and the notices. */
    internal val contents: ContentsPanel get() = contentsPanel
    internal val bar: EbookToolbar get() = toolbar
    internal val fixedLayoutBar: Node get() = noticeBar
    internal val overlayLabel: Label get() = overlayText
    internal val overlayShown: Boolean get() = overlay.isVisible
    internal val splitPane: SplitPane get() = split.node
    internal val topOffsetWhole: Int? get() = if (pageReady) topWhole() else null
    internal val currentPosition: Int get() = readingPosition

    @Throws(IOException::class)
    override fun reload() {
        if (disposed) return
        val changed = stamp.update()
        if (loaded == null) {
            // Nothing is shown yet (still loading, or the first open failed): read it as the first open.
            startLoad(null, firstOpen = true)
            return
        }
        if (!changed) return
        // The chapter too: one without text has the offset of the next. A stale one is not believed (chapterFor).
        val at = if (pageReady) topWhole() ?: readingPosition else readingPosition
        startLoad(at, firstOpen = false, chapter = shown?.chapter ?: requested)
    }

    /** Follows the book to [to] (the explorer moved it): the position is saved under the new name from now on. */
    override fun moved(to: Path): Boolean {
        if (disposed || to.extension.lowercase() != "epub") return false
        // No flush: the data was re-keyed to the new name already, so a pending offset has to be written there, by the
        // writer, which reads the file when it runs.
        location.file = to
        return true
    }

    override fun focusText() = webView.requestFocus()

    override fun focus() = pendingFocus.request(root) { if (!disposed) focusText() }

    override fun dispose() {
        if (disposed) return
        onDispose.toList().forEach { it() }
        if (scrollTimer.status == Animation.Status.RUNNING) recompute(follow = false)
        disposed = true
        loadGeneration++
        pageGeneration++
        pendingFocus.cancel()
        scrollTimer.stop()
        loadExecutor.shutdownNow()
        position.close()
        engine.loadContent("")
    }
}
