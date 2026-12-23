package dev.sluide.editors.preview

import dev.sluide.editors.core.FileViewHost
import javafx.scene.web.WebEngine
import java.io.IOException
import java.nio.file.Path

/** How a [PreviewFileView] renders a file. */
interface Preview {
    /**
     * Shows [text], the content of [file], in [engine]; the page is to use dark colours if [dark] and may use the files
     * in [root] (see [root]). A preview that computes its page in the background may load nothing and keep the page
     * shown until it calls [attach]'s rerender (`PlantUmlPreview`). The view then still counts a load as started, so
     * the page's next load counts as ours: a page that loaded itself again in between would not be stopped, which only
     * a page with scripts of its own can do.
     */
    @Throws(IOException::class)
    fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    )

    /**
     * Called once by the view showing this preview, on the FX thread, before the first [load]: [rerender] makes the
     * view render again (it calls [load] again with the text it shows, even if unchanged), [host] gives the
     * view's current host (null until set, e.g. in tests). A preview that computes its page in the background keeps
     * them and calls [rerender] on the FX thread when done. Only previews created per view
     * ([PreviewFileViewer.newPreview]) may keep them.
     *
     * [rerender] does nothing while the view is stopped (it calls [load] again when it resumes) and after [detach], so
     * a background preview caches its result for the next [load].
     */
    fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {}

    /**
     * Called once when the view is disposed, on the FX thread; the preview drops what [attach] gave it and stops its
     * work.
     */
    fun detach() {}

    /** Called when the view is wiped, on the FX thread: the preview drops what it keeps of the text. */
    fun wipe() {}

    /** Whether the page has `sluide.scrollToLine` and blocks with `data-line`, so it can scroll with the source. */
    val syncsScroll: Boolean get() = false

    /**
     * Whether the page's texts carry their source offsets and it has the text marks (`TextMarks`), so that it can show
     * the source's highlight (`PreviewHighlightMirror`).
     */
    val mirrorsHighlights: Boolean get() = false

    /**
     * Whether the page brings our script (`preview.js`): it follows the colour scheme (`sluide.setDark`) and hands
     * link clicks to the view.
     */
    val hasOwnScript: Boolean get() = true

    /**
     * Whether the page carries the source's offsets (`<span data-o>` text runs, `TextMarks`) and lines (`data-line`
     * blocks) of the text it shows: a double-click in the preview then jumps to that place in the source
     * (`sluide.sourceAt`, in every page's script).
     */
    val jumpsToSource: Boolean get() = false

    /**
     * The box of the task item that starts on [line] (0-based) of [text], or null if no task item starts there; a
     * primary click on a task box in the page flips it in the source while the page is current (`PreviewTaskToggle`).
     * By default null: the preview's boxes are not clickable. A preview that implements it sets [togglesTasks] too, and
     * renders its boxes as `disabled` inputs, so that the page never flips them itself. [line] comes from the page and
     * may lie beyond [text] (raw HTML can carry any `data-line`): the answer is null then, never an exception. Called on
     * the FX thread.
     */
    fun taskBox(
        text: String,
        line: Int,
    ): TaskBox? = null

    /**
     * Whether the preview finds the task items of its pages ([taskBox]): only then does a click on a box ask the page and
     * [taskBox], and the boxes show a pointer (the view sets the body class `task-boxes` on every page of its own that it
     * loads, if the page has our script, [hasOwnScript]). Its boxes are `disabled` inputs.
     */
    val togglesTasks: Boolean get() = false

    /** Whether [load] uses its `root`, so that the page has to be loaded again when the root changes. */
    val usesRoot: Boolean get() = false

    /** The folder whose files the page for [file] may use, given the [projectFolder] the view belongs to. */
    fun root(
        file: Path,
        projectFolder: Path?,
    ): Path = projectFolder?.takeIf { file.startsWith(it) } ?: file.parent

    /**
     * A message the view shows above the page for [text], a known limitation of this preview that the user should be
     * told about, or null for none. Asked whenever a page of [text] replaces the shown one, on the FX thread.
     */
    fun limitation(text: String): String? = null

    /** Whether the page's own scripts may run when the user allows it (a toolbar toggle, off by default). */
    val offersScripts: Boolean get() = false

    /**
     * Whether the preview at [location] still shows the page for [file]; anything else is a navigation away, which
     * the view turns back. Pages loaded from a string have no location.
     */
    fun isOwnPage(
        location: String?,
        file: Path,
    ): Boolean = isPageFromString(location)

    /** Where [href], a link clicked or followed in the page for [file], leads. */
    fun linkTarget(
        href: String,
        file: Path,
    ): LinkTarget? = resolveLink(href, file.parent)

    /**
     * Called on the FX thread when a linked node [id] of the page's diagram is clicked (the ids the page lists in
     * `data-node-links` on its `pre.mermaid`, `mermaid.js`); the preview opens what the node stands for through [host].
     * By default nothing.
     */
    fun openNode(
        id: String,
        host: FileViewHost,
    ) {}

    /** What a newly opened view shows. */
    val defaultMode: PreviewMode get() = PreviewMode.SPLIT

    /**
     * Whether the page is a zoomable image or diagram (`sluide.setZoom`): the view then zooms it in the page, with Fit
     * ([PageZoom]), its zoom controls ([ZoomControls]) on the left of the toolbar. Every other preview zooms as a
     * document ([WebViewZoomTarget], `WebView.zoom`), without Fit, its controls before the mode toggles.
     */
    val zooms: Boolean get() = false

    /**
     * Whether the images and diagrams in the page can be maximized (ADR 0219). It only declares so: the preview's pages
     * must load [FigureAssets.all] themselves, which shows the icon. Not for a page that is itself one zoomable image or
     * diagram ([zooms]), which is refused.
     */
    val maximizesFigures: Boolean get() = false

    /**
     * Whether the page has foldable `<details>` elements and `sluide.setAllOpen`: the view then has Collapse All and
     * Expand All buttons ([FoldControls]) while it shows the preview.
     */
    val folds: Boolean get() = false

    /**
     * Whether the preview can put its text formatted on the clipboard ([formatted]): the view then has a Copy Formatted
     * button ([CopyFormattedControls]) after the fold buttons while it shows the preview.
     */
    val copiesFormatted: Boolean get() = false

    /** The formatted plain text of [text] to copy, or why there is none; only called if [copiesFormatted]. */
    fun formatted(text: String): Formatted = error("This preview does not copy its text formatted")

    /** Whether the preview has headings ([outline]), so that the view has a table of contents ([TableOfContents]). */
    val hasOutline: Boolean get() = false

    /**
     * The items of the preview's Export menu (empty: no menu); the Export button sits beside the table of contents'
     * button, the zoom controls or the fold controls, so only previews with an [outline][hasOutline] or that
     * [zoom][zooms] or [fold][folds] show it.
     */
    val exports: List<FileExport> get() = emptyList()

    /**
     * Buttons of the preview's own ([PreviewAction]), on the right of the toolbar before the mode toggles, while the
     * preview shows; asked once, when the view is created.
     */
    val actions: List<PreviewAction> get() = emptyList()

    /**
     * Toggle buttons of the preview's own ([PreviewToggle]), on the left of the toolbar after the fold buttons and Copy
     * Formatted, before the editor extensions' items, while the preview shows; asked once, when the view is created.
     * The preview observes each [PreviewToggle.selected] and renders again ([attach]'s rerender) when it changes.
     */
    val toggles: List<PreviewToggle> get() = emptyList()

    /**
     * Dropdowns of the preview's own ([PreviewChoice]), on the right of the toolbar before the [actions] and Export,
     * while the preview shows; asked once, when the view is created.
     */
    val choices: List<PreviewChoice<*>> get() = emptyList()

    /**
     * Called on the FX thread whenever the view applies its colour scheme: when the scheme changes (also once before
     * the first [load], with the scheme the view starts in, [page] null) and after every page load, with the engine
     * whose page has just loaded (a page with [own script][hasOwnScript] can then be told what the preview keeps
     * apart from the page, e.g. the choice of a [PreviewChoice]); [dark] is the app's scheme.
     */
    fun themed(
        dark: Boolean,
        page: WebEngine?,
    ) {}

    /**
     * The headings of [text] for the table of contents, or `null` if the preview has none ([hasOutline]).
     */
    fun outline(text: String): List<Heading>? = null

    /**
     * How the preview follows the editor's unsaved text while live preview is on ([LivePreview], ADR 0209); null: it
     * updates on save only. With [LiveUpdate.MORPH], [LiveUpdate.SWAP] and [LiveUpdate.RELOAD] the view builds every
     * page with [prepare] and [build], also on save, and never calls [load]; with [LiveUpdate.LOAD] or null it calls
     * [load] as before.
     */
    val liveUpdate: LiveUpdate? get() = null

    /**
     * What a live update is expected to cost before one was measured ([LiveBudget]); by default the estimate of
     * [liveUpdate]'s mechanism. A preview whose updates grow faster with the text overrides it (Markdown).
     */
    val liveCost: LiveCost get() = LiveCost.of(liveUpdate)

    /**
     * Called on the FX thread right before each [build], with the view's engine: what [build] needs of the page shown
     * or of the view (e.g. its folds), handed to [build] as its `state`. By default nothing.
     */
    fun prepare(engine: WebEngine): Any? = null

    /**
     * The page of [text], the content of [file], as [load] would show it ([dark] colours, files of [root]), with the
     * [state] [prepare] gave; [BuiltPage.problem] if [text] does not parse. Runs on the shared build thread, not the FX
     * thread: it touches no FX state and keeps no state between calls but what is safe on any thread. Required for
     * [LiveUpdate.MORPH], [LiveUpdate.SWAP] and [LiveUpdate.RELOAD].
     */
    fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage = error("This preview does not build its pages")

    /**
     * Called once by the view, on the FX thread, before the first [load]: a [LiveUpdate.LOAD] preview whose text turns
     * out not to parse after its asynchronous work keeps its last page and calls [report] on the FX thread with the
     * parser's message, and with null once a text parses again; the view shows the message above the page.
     */
    fun onProblem(report: (String?) -> Unit) {}
}

/** Whether a `WebView` at [location] shows a page loaded from a string (`loadContent`), which has no location. */
fun isPageFromString(location: String?): Boolean = location.isNullOrEmpty() || location == "about:blank"

/** Refuses the combinations of features whose toolbar buttons or page scripts would clash in a [PreviewFileView]. */
internal fun Preview.requireCompatible() {
    // They would share the left of the toolbar, and pages that run their own scripts have no in-page zoom of ours.
    require(!(offersScripts && zooms)) { "A preview cannot both offer scripts and zoom" }
    require(!(hasOutline && (offersScripts || zooms))) {
        "A preview with an outline cannot offer scripts or zoom"
    }
    require(!(folds && (offersScripts || zooms || hasOutline))) {
        "A preview that folds cannot offer scripts, zoom or have an outline"
    }
    // The zoomed image or diagram is the whole page, and a click on it zooms.
    require(!(maximizesFigures && zooms)) {
        "A preview that zooms its image or diagram in the page cannot maximize figures"
    }
    // The Copy Formatted button sits beside the fold buttons.
    require(!copiesFormatted || folds) { "A preview that copies its text formatted must fold" }
}

/** What a [PreviewFileView] shows. */
enum class PreviewMode(
    val label: String,
) {
    SOURCE("Source"),
    SPLIT("Split"),
    PREVIEW("Preview"),
}
