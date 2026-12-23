package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.DiskContent
import dev.sluide.editors.core.FileContent
import dev.sluide.editors.core.FileViewHost
import javafx.application.ColorScheme
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A preview view in a scene of 800 x 600 whose figures the tests of [FigureLink] maximize, and what they ask of it. */
internal abstract class MaximizedFigureTestBase {
    @TempDir
    lateinit var dir: Path

    protected val container = StackPane()
    protected lateinit var preview: FakeLivePreview
    protected lateinit var view: PreviewFileView

    /** The document's page. */
    protected lateinit var document: FiguresPage

    /** The web pages the view opened. */
    protected val opened = CopyOnWriteArrayList<URI>()

    /** Shows the scene, from the test class's own `@Start`. */
    protected fun showScene(stage: Stage) {
        stage.scene = Scene(container, 800.0, 600.0)
        // The stage is another test's too, which may have changed its size.
        stage.sizeToScene()
        stage.show()
    }

    @AfterEach
    fun disposeView() =
        fx {
            if (::view.isInitialized) view.dispose()
            container.scene.preferences.colorScheme = ColorScheme.LIGHT
        }

    protected fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    protected fun until(condition: () -> Boolean) = document.until(condition)

    /** An image [id] all in [colour]. */
    protected fun image(
        id: String,
        colour: String = "gray",
        width: Int = 2000,
        height: Int = 1500,
    ) = "<p>${FigureSamples.image(id, width, height, colour = colour)}</p>"

    /** A diagram of [source] with what it [shows]: a [drawing], an error ([BAD]) or its text while it is not drawn. */
    protected fun diagram(
        source: String,
        shows: String,
    ) = "<pre id=\"$source\" data-figure=\"svg\" data-figure-failed=\".bad\" data-source=\"$source\">$shows</pre>"

    protected fun drawing(colour: String) =
        "<svg width=\"2000\" height=\"1500\" viewBox=\"0 0 2000 1500\">" +
            "<rect width=\"2000\" height=\"1500\" fill=\"$colour\"></rect></svg>"

    /** A live view of `zero` followed by [appendix], its page loaded. */
    protected fun show(
        appendix: String,
        update: LiveUpdate = LiveUpdate.MORPH,
        mode: PreviewMode = PreviewMode.PREVIEW,
        confidential: Boolean = false,
        gathering: Duration = Duration.ofMillis(100),
        wrap: (FakeLivePreview) -> Preview = { it },
    ) {
        preview = FakeLivePreview(update, maximizesFigures = true).also { it.appendix = appendix }
        val file = dir.resolve("a.prv").apply { writeText("zero") }
        val content =
            object : FileContent by DiskContent(file) {
                override val confidential = confidential
            }
        view =
            fx {
                PreviewFileView(
                    file,
                    CoreHighlighters.json,
                    wrap(preview),
                    content = content,
                    liveFloor = Duration.ofMillis(50),
                    figureGathering = gathering,
                ).also { it.host = host() }
            }
        document = FiguresPage(view.webView)
        fx {
            container.children.setAll(view.node)
            view.mode.set(mode)
            view.liveEnabled.set(true)
        }
        awaitText("zero")
        until { document.script("Array.from(document.images).every(function (i) { return i.complete })") == true }
        document.settle()
    }

    protected fun host() =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {
                opened += uri
            }
        }

    protected fun awaitText(text: String) =
        until {
            fx { view.isLoaded } &&
                document.script("(document.getElementById('text') || { title: null }).title") == text
        }

    /** Turns the document's text into [text], followed by [appendix]. */
    protected fun edit(
        text: String,
        appendix: String,
    ) {
        preview.appendix = appendix
        fx { view.source.replaceText(text) }
        awaitText(text)
    }

    protected val open get() = fx { view.figures.view }

    protected val counter get() = fx { assertNotNull(view.figures.view).counter.text }

    /** Maximizes the figure at [index] as the page's icon does, and waits until it shows. */
    protected fun maximize(index: Int = 0): FiguresPage {
        fx { view.bridge.maximize(index) }
        return awaitOpen()
    }

    protected fun awaitOpen(): FiguresPage {
        val page = FiguresPage(assertNotNull(open, "a figure is maximized").webView)
        until { page.script("!!$FIGURE && !!$FIGURE.getAttribute('data-width')") == true }
        page.settle()
        return page
    }

    protected fun FiguresPage.colour(): Color =
        fx { web.snapshot(null, null).let { it.pixelReader.getColor(it.width.toInt() / 2, it.height.toInt() / 2) } }

    /** Waits until the maximized page paints [colour] in its middle. */
    protected fun FiguresPage.await(colour: Color) {
        runCatching { until { colour() == colour } }
        assertEquals(colour, colour())
    }

    protected fun FiguresPage.width() = (script("$FIGURE.getBoundingClientRect().width") as Number).toDouble()

    protected fun FiguresPage.scroll() =
        (script("scrollX") as Number).toDouble() to (script("scrollY") as Number).toDouble()

    protected fun awaitClosed() {
        runCatching { until { open == null } }
        assertNull(open, "closed")
    }

    /** Waits until a change of the document has reached the view, by the next one after it. */
    protected fun awaitRefresh() {
        val before = lists()
        fx { view.bridge.figuresChanged() }
        until { lists() > before }
    }

    /** How often the document's page was asked for its figures, since this was first called. */
    protected fun lists(): Int =
        (
            document.script(
                "(function (f) { if (window.lists === undefined) { window.lists = 0; var list = f.list; " +
                    "f.list = function () { window.lists++; return list(); }; } return window.lists; })(sluide.figures)",
            ) as Number
        ).toInt()

    protected companion object {
        /** The shown figure's element. */
        const val FIGURE = OpenFigureView.FIGURE

        /** What a diagram that does not parse shows. */
        const val BAD = "<span class=\"bad\">no</span>"
    }
}
