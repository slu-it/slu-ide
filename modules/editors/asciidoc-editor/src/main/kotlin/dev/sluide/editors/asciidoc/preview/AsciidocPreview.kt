package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.ConversionContext
import dev.sluide.editors.asciidoc.engine.EngineNotReady
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.LiveCost
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import javafx.application.Platform
import javafx.scene.web.WebEngine
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * AsciiDoc rendered by Asciidoctor ([AsciidocConversions], ADR 0210) into an [AsciidocPage], scrolling with the
 * source; one per view ([attach]), with its own sessions of the [fences] that draw its diagram blocks.
 *
 * Pages are [built][build] on the view's build thread, the only thread that converts and touches the sessions. The
 * engine starts when the first view attaches; until it is ready a build shows "Starting Asciidoctor…" and asks the
 * engine once to call back, on the FX thread, which renders again. The folders of the files a conversion included
 * are found on the build thread ([IncludeFolders]) and handed to the FX thread ([runLater]), where [IncludeWatch]
 * watches them through [watch] and renders again when one changes on disk. [attach], [detach], [wipe] and those callbacks run on the FX thread.
 */
internal class AsciidocPreview(
    private val engine: AsciidocConversions,
    private val fences: FenceRenderers,
    private val highlighters: (String) -> SyntaxHighlighter?,
    watch: (Path, (List<Path>) -> Unit) -> AutoCloseable,
    private val runLater: (Runnable) -> Unit = Platform::runLater,
) : Preview {
    @Volatile
    private var rerender: () -> Unit = {}

    private val sessions = fences.sessions({ rerender() }, runLater)

    private val page = AsciidocPage(highlighters)

    /** The root of the last build, set on the build thread: what the export resolves includes and styles in. */
    @Volatile
    private var lastRoot: Path? = null

    private val includes = IncludeWatch(watch, { rerender() })

    /**
     * Counts the [wipe]s and the [detach]; the included files of a build that began before the latest are not watched.
     */
    private val generation = AtomicInteger()

    /** Whether a build asked the engine to call back once it is ready. */
    private val waiting = AtomicBoolean()

    override fun attach(
        rerender: () -> Unit,
        host: () -> FileViewHost?,
    ) {
        this.rerender = rerender
        engine.start()
    }

    override fun detach() {
        // A late callback of the engine, a fence or a watch does nothing.
        rerender = {}
        generation.incrementAndGet()
        includes.close()
        sessions.close()
    }

    override fun wipe() {
        generation.incrementAndGet()
        includes.close()
    }

    /**
     * Never called: the view builds the pages of a [LiveUpdate.MORPH] preview off the FX thread ([build]), and the
     * engine refuses the FX thread.
     */
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) {}

    override val liveUpdate get() = LiveUpdate.MORPH

    /** Measured in the spike (ADR 0210): 5 ms for 2 KB, 135 ms for 190 KB, warm. */
    override val liveCost get() = LiveCost(10.0, 0.57)

    /** The page is light whatever [dark] says ([AsciidocPage]). */
    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage {
        val began = generation.get()
        lastRoot = root
        val result =
            try {
                engine.convert(text, file, root)
            } catch (_: EngineNotReady) {
                if (waiting.compareAndSet(false, true)) engine.whenReady { rerender() }
                return AsciidocPage.message("Starting Asciidoctor…")
            } catch (e: IllegalStateException) {
                return AsciidocPage.message("Asciidoctor could not start: ${(e.cause ?: e).message}")
            }
        // Against the root's real path, as the engine lists the included files.
        val included = IncludeFolders.of(result.included, ConversionContext.realPathOrNull(root) ?: root)
        runLater { if (generation.get() == began) includes.follow(included) }
        return page.built(result, file.parent, sessions, text)
    }

    /** Built when first asked: the base preview of the file viewer is never shown and never exports. */
    override val exports by lazy {
        listOf(AsciidocHtmlExport(engine, highlighters, fences, { file -> lastRoot ?: file.parent }))
    }

    override val syncsScroll get() = true

    override val maximizesFigures get() = true

    /** Block lines only: the page has no source offsets, so a double-click goes to the start of its block's line. */
    override val jumpsToSource get() = true

    override val usesRoot get() = true

    override val togglesTasks get() = true

    override fun taskBox(
        text: String,
        line: Int,
    ) = AsciidocTaskBoxes.at(text, line)

    override val hasOutline get() = true

    override fun outline(text: String) = AsciidocOutline.headings(text)

    override fun limitation(text: String) = stemLimitation(text)
}
