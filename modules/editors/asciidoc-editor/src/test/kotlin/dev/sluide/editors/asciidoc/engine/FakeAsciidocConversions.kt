package dev.sluide.editors.asciidoc.engine

import javafx.application.Platform
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * [AsciidocConversions] without JRuby, for the tests of the engine's users: [ready] is set by the test,
 * [becomeReady] and [failStart] end the start as the real engine does (callbacks through [dispatch], once each), and
 * [convert] answers with [answer] and records its [calls]. Like the real engine, [convert] throws [EngineNotReady]
 * before the start ended, `IllegalStateException` after a failed start and on the FX thread ([onFxThread]), and
 * [whenReady] counts a start.
 *
 * [dispatch] stands for `Platform.runLater`; the default runs a callback at once.
 */
internal class FakeAsciidocConversions(
    private val dispatch: (Runnable) -> Unit = Runnable::run,
    private val onFxThread: () -> Boolean = Platform::isFxApplicationThread,
) : AsciidocConversions {
    data class Call(
        val text: String,
        val file: Path,
        val root: Path,
        val thread: Thread,
    )

    @Volatile
    override var ready = false

    @Volatile
    var failure: Throwable? = null

    private val startCount = AtomicInteger()

    /** How often [start] (or [awaitReady], [whenReady]) was called. */
    val starts: Int get() = startCount.get()

    /** What [convert] returns; by default a page with the text as one paragraph. */
    @Volatile
    var answer: (text: String, file: Path, root: Path) -> AsciidocResult = { text, _, _ -> result("<p>$text</p>") }

    val calls: MutableList<Call> = Collections.synchronizedList(mutableListOf())

    private val waiting = mutableListOf<() -> Unit>()

    override fun start() {
        startCount.incrementAndGet()
    }

    override fun whenReady(callback: () -> Unit) {
        start()
        synchronized(waiting) {
            if (!ready && failure == null) {
                waiting += callback
                return
            }
        }
        dispatch(Runnable(callback))
    }

    /** Ends the start: ready, and the waiting callbacks run. */
    fun becomeReady() = settle { ready = true }

    /** Ends the start with [error]: [convert] throws, and the waiting callbacks run. */
    fun failStart(error: Throwable) = settle { failure = error }

    private fun settle(change: () -> Unit) {
        val callbacks =
            synchronized(waiting) {
                change()
                waiting.toList().also { waiting.clear() }
            }
        callbacks.forEach { dispatch(Runnable(it)) }
    }

    /**
     * Counts a start, then polls until [becomeReady] or [failStart] (from another thread) or [cancelled], which is asked
     * before readiness, as the real engine does: a cancelled wait is false even for a ready engine, and an interrupted one is false with the flag set again.
     */
    override fun awaitReady(cancelled: () -> Boolean): Boolean {
        check(!onFxThread()) { "AsciiDoc is converted off the FX thread" }
        start()
        try {
            while (!cancelled()) {
                if (ready || failure != null) return ready
                Thread.sleep(5)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return false
    }

    override fun convert(
        text: String,
        file: Path,
        root: Path,
    ): AsciidocResult {
        check(!onFxThread()) { "AsciiDoc is converted off the FX thread" }
        failure?.let { throw IllegalStateException("Asciidoctor failed to start", it) }
        if (!ready) throw EngineNotReady()
        calls += Call(text, file, root, Thread.currentThread())
        return answer(text, file, root)
    }

    companion object {
        /** A result with [body] and nothing else unless given. */
        fun result(
            body: String,
            diagrams: List<DiagramBlock> = emptyList(),
            included: Set<Path> = emptySet(),
            problems: List<AsciidocProblem> = emptyList(),
            anchors: Map<String, Int> = emptyMap(),
            title: String? = null,
            stylesheet: String? = null,
            stylesdir: String? = null,
            imagesdir: String? = null,
        ) = AsciidocResult(body, diagrams, included, problems, anchors, title, stylesheet, stylesdir, imagesdir)
    }
}
