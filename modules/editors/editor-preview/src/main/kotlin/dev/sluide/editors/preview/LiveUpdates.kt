package dev.sluide.editors.preview

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.FileViewHost
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.beans.property.BooleanProperty
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.beans.property.SimpleBooleanProperty
import javafx.scene.web.WebEngine
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ExecutorService

/** The one thread that builds every view's pages ([Preview.build]); a wiped view's parser caches are scrubbed there too. */
internal val previewBuildThread: ExecutorService by lazy { NamedThreads.single("preview-build") }

/** A live build's start and the length of its text: its update is measured once its page shows. */
internal class LiveMeasure(
    val startedNanos: Long,
    val length: Int,
)

/**
 * The live updates of a [PreviewFileView] (ADR 0209): while [enabled], the [preview] has a [Preview.liveUpdate] and
 * its side [shows][previewShows], the view [follows] the editor's text: [edited] waits for typing to pause (the
 * [LiveBudget]'s debounce, at least [floor]) and then has the view [update]; [changed] does at once. A view whose
 * updates would take longer than [limit] is [blocked] (save-only) until its text is short enough again. Pages are
 * [built][build] on [previewBuildThread], the newest request winning; the time from a live build's start to its page
 * [loaded] whole or [updated] in place is measured. A preview that [offers scripts][Preview.offersScripts] is not
 * followed while [scriptsRun] (the view's Scripts toggle). FX thread.
 */
internal class LiveUpdates(
    private val preview: Preview,
    private val previewShows: () -> Boolean,
    private val editorText: () -> String,
    private val scriptsRun: () -> Boolean,
    private val update: () -> Unit,
    floor: Duration,
    limit: Duration,
) {
    /** Whether the view follows the editor's text; its own and off until [attach]ed to a [LivePreview]. */
    val enabled: BooleanProperty = SimpleBooleanProperty(false)

    private val blockedWrapper = ReadOnlyBooleanWrapper(false)

    /** Whether the view's updates got too slow, so that it shows the saved text only; false while it does not follow. */
    val blocked: ReadOnlyBooleanProperty = blockedWrapper.readOnlyProperty

    private val budget = LiveBudget(preview.liveCost, floor, limit)
    private val builds = PageBuilds(previewBuildThread, Platform::runLater)
    private val pause = PauseTransition().apply { setOnFinished { changed() } }

    /** The length of the editor's text when last looked at, for the next debounce. */
    private var length = 0

    /** The measure of the live build whose page is loading whole. */
    private var measuring: LiveMeasure? = null

    /** The shared switch followed, once attached. */
    private var shared: BooleanProperty? = null
    private var disposed = false

    init {
        // On: the editor's text if it fits the budget; off: the saved text.
        enabled.addListener { _, _, _ -> update() }
    }

    /**
     * The editor's text if the view is to show it rather than the saved one (the switch on, a live preview, its side
     * showing), unless the budget, asked here, finds it too large; else null.
     */
    fun followed(): String? {
        if (!wanted()) {
            // Shown as blocked only while it follows; the budget keeps its state for when it does again.
            blockedWrapper.set(false)
            return null
        }
        val text = editorText()
        length = text.length
        blockedWrapper.set(budget.blocks(length))
        return text.takeUnless { blocked.get() }
    }

    /** A page whose scripts run is not followed: they would run again on every keystroke, so it updates on save only. */
    private fun wanted() =
        enabled.get() && preview.liveUpdate != null && previewShows() && !(preview.offersScripts && scriptsRun())

    /** The editor's text changed: the view updates once typing pauses. */
    fun edited() {
        if (!wanted()) return
        pause.duration = javafx.util.Duration.millis(budget.debounceMillis(length).toDouble())
        pause.playFromStart()
    }

    /**
     * Whether the view follows the editor may have changed (its mode, the switch, typing paused), or a click in the page
     * changed the text (a task box, `PreviewTaskToggle`): updates at once. A debounce still pending then finds the
     * text shown already.
     */
    fun changed() {
        if (followed() != null) update()
    }

    /**
     * Builds the page of [text] off the FX thread with the [preview]'s state of [engine] and hands it to [apply] with
     * its measure if it is [live] (of the [followed] text); [fail] gets what the build threw. The body of a page to be
     * updated in place ([LiveUpdate.MORPH], [LiveUpdate.SWAP]) is [prepared][prepareBody] there too.
     */
    fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        engine: WebEngine,
        live: Boolean,
        apply: (BuiltPage, LiveMeasure?) -> Unit,
        fail: (Throwable) -> Unit,
    ) {
        val state = preview.prepare(engine)
        val inPlace = preview.liveUpdate == LiveUpdate.MORPH || preview.liveUpdate == LiveUpdate.SWAP
        builds.request({
            val page = preview.build(text, file, dark, root, state)
            if (inPlace) BuiltPage(page.html, page.frame, prepareBody(page.body), page.problem) else page
        }, { page, started -> apply(page, if (live) LiveMeasure(started, text.length) else null) }, fail)
    }

    /** The view loads a page whole: [measure], if any, is taken once it has [loaded]. */
    fun loading(measure: LiveMeasure?) {
        measuring = measure
    }

    /** The view's page loaded: a live build's update is measured. */
    fun loaded() {
        val measure = measuring ?: return
        measuring = null
        measured(measure)
    }

    /** The view updated its page in place: a live build's update is measured now. */
    fun updated(measure: LiveMeasure?) {
        if (measure != null) measured(measure)
    }

    private fun measured(measure: LiveMeasure) {
        budget.measured(measure.length, (System.nanoTime() - measure.startedNanos) / 1_000_000)
        blockedWrapper.set(budget.blocks(measure.length))
    }

    /** The view stopped: waits for nothing and drops the builds requested so far. */
    fun pause() {
        pause.stop()
        builds.cancel()
    }

    /** Scrubs the parser caches of the build thread ([scrubParserCaches]) once the builds requested so far are done. */
    fun scrubBuildThread() = builds.afterBuilds(::scrubParserCaches)

    /** Follows the [LivePreview] of [host]'s window, unless it follows one already, has none or was disposed. */
    fun attach(host: FileViewHost?) {
        if (shared != null || disposed) return
        val live = host?.windowService(LivePreview::class.java) ?: return
        shared = live.enabled.also(enabled::bindBidirectional)
    }

    /** Stops for good and stops following the shared switch, which outlives the view. */
    fun dispose() {
        disposed = true
        pause()
        shared?.let(enabled::unbindBidirectional)
        shared = null
    }
}
