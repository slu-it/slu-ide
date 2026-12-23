package dev.sluide.editors.preview

import javafx.application.ColorScheme
import javafx.event.Event
import javafx.scene.input.KeyCode
import javafx.scene.paint.Color
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.net.URI
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The maximized figure of a preview view (ADR 0219): opened from the page's icon, stepping, following the document and
 * closing. Needs a display: two pages of WebKit, real mouse events.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureLinkUiTest : MaximizedFigureTestBase() {
    @Start
    fun start(stage: Stage) = showScene(stage)

    @ParameterizedTest
    @ValueSource(doubles = [1.0, 2.0])
    fun `a click on the icon of a figure maximizes it over the document`(zoom: Double) {
        show(image("one", "red") + image("two", "blue"))
        fx { view.webView.zoom = zoom }
        document.settle()
        document.script("document.getElementById('two').scrollIntoView()")
        document.settle()
        document.moveTo(100.0, 100.0)
        val icon = assertNotNull(document.icon())

        document.clickAt(icon.x, icon.y)

        val page = awaitOpen()
        page.await(Color.BLUE)
        assertEquals("2 / 2", counter)
        assertTrue(fx { assertNotNull(view.figures.view).zoom.fit })
        assertEquals(
            listOf(view.webView, open?.node, view.noticeView.node),
            fx { view.pages.children.toList() },
            "over the document, under the notice",
        )
        assertEquals(
            fx { view.pages.width to view.pages.height },
            fx {
                open?.node?.layoutBounds?.let {
                    it.width to
                        it.height
                }
            },
        )
        assertEquals(zoom, fx { view.webView.zoom }, "the document's zoom stays")
    }

    @Test
    fun `what cannot be shown opens nothing`() {
        show(image("one") + diagram("bad", BAD) + diagram("pending", "text") + image("small", width = 20, height = 20))
        assertEquals(emptyList(), fx { view.figures.figures })
        for (index in listOf(1, 2, 3, 4, -1)) {
            fx { view.bridge.maximize(index) }
            assertNull(open, "$index")
        }
        document.script("sluide.figures = null")
        fx { view.bridge.maximize(0) }
        assertNull(open, "without the script")
    }

    @Test
    fun `while the document's page loads, the view stays as it is and none opens`() {
        show(image("one", "red") + image("two", "blue"), LiveUpdate.RELOAD)
        maximize(1)
        HeldImageServer().use { server ->
            // Without the shown figure, and loading until the server answers.
            preview.appendix = image("one", "red") + "<iframe src=\"${server.address}/held.png\"></iframe>"
            fx { view.source.replaceText("one") }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS))
            until { document.states() == listOf(FigureState.DRAWN) }
            assertFalse(fx { view.isLoaded })

            fx { assertNotNull(open).previousButton.fire() }
            assertNotNull(open, "after a step")
            fx { view.figures.refresh() }
            // No signal for what must not happen; longer than the pause that gathers changes.
            Thread.sleep(300)
            assertNotNull(open, "after a change")

            fx { view.figures.close() }
            fx { view.bridge.maximize(0) }
            assertNull(open)
        }
    }

    @Test
    fun `a page that lists a figure but does not give it leaves what shows`() {
        show(image("one", "red"))
        val page = maximize()
        document.script("sluide.figures.content = function () { return null; }")
        edit("one", image("new", "lime") + image("one", "red"))
        runCatching { until { counter == "2 / 2" } }
        assertEquals("2 / 2", counter)
        page.await(Color.RED)
    }

    @Test
    fun `previous and next go through the drawn figures, each opens fitted`() {
        show(image("one", "red") + diagram("bad", BAD) + image("two", "blue") + diagram("d", drawing("lime")))
        val page = maximize()
        assertEquals("1 / 3", counter)
        fx { open?.zoom?.actualSize() }

        fx { assertNotNull(open).nextButton.fire() }
        page.await(Color.BLUE)
        assertEquals("2 / 3", counter)
        assertTrue(fx { assertNotNull(open).zoom.fit })
        document.fx { Event.fireEvent(page.web, keyPress(KeyCode.RIGHT, shortcut = false)) }
        page.await(Color.LIME)
        assertEquals("3 / 3", counter)
        // The end: it stays.
        document.fx { Event.fireEvent(page.web, keyPress(KeyCode.RIGHT, shortcut = false)) }
        assertEquals("3 / 3", counter)

        fx { assertNotNull(open).previousButton.fire() }
        page.await(Color.BLUE)
        assertEquals("2 / 3", counter)
    }

    @Test
    fun `a step goes by the figures the document has at that moment`() {
        show(image("one", "red") + image("two", "blue"))
        val page = maximize(1)
        // Changed without a word: a script of the page that has not told yet.
        document.script(
            "var two = document.getElementById('two').parentNode; two.parentNode.insertBefore(" +
                "Object.assign(document.createElement('p'), { innerHTML: '<img src=\"" +
                "${FigureSamples.svgUri("width='900' height='900' style='background: lime'")}\">' }), two)",
        )
        until { document.states() == List(3) { FigureState.DRAWN } }

        fx { assertNotNull(open).previousButton.fire() }
        page.await(Color.LIME)
        assertEquals("2 / 3", counter)
    }

    @Test
    fun `a step from a figure that is gone closes the view`() {
        show(image("one", "red") + image("two", "blue"))
        maximize(1)
        document.script("document.getElementById('two').remove()")
        fx { assertNotNull(open).previousButton.fire() }
        assertNull(open)
    }

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP", "RELOAD"])
    fun `an edit changes the shown figure and keeps the scale and the place`(update: LiveUpdate) {
        show(diagram("a", drawing("red")), update)
        val page = maximize()
        val shown = open
        fx { assertNotNull(open).zoom.actualSize() }
        page.script("scrollTo(600, 400)")

        edit("one", diagram("b", drawing("blue")))

        page.await(Color.BLUE)
        assertSame(shown, open)
        assertEquals(2000.0, page.width())
        assertEquals(600.0 to 400.0, page.scroll())
    }

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP", "RELOAD"])
    fun `a figure inserted before the shown one moves only the counter`(update: LiveUpdate) {
        show(image("one", "red") + image("two", "blue"), update)
        val page = maximize(1)
        assertEquals("2 / 2", counter)
        page.script("window.same = $FIGURE")

        edit("one", image("new", "lime") + image("one", "red") + image("two", "blue"))

        runCatching { until { counter == "3 / 3" } }
        assertEquals("3 / 3", counter)
        assertEquals(true, page.script("same === $FIGURE"), "not even swapped")
        page.await(Color.BLUE)
    }

    @Test
    fun `an image stays the shown one while its source is typed beside others without a source`() {
        // What AsciiDoc makes of a missing or a remote image: all of them have the same id.
        val none = "<p><img alt=\"\"></p>"

        fun page(shown: String) = image("one", "lime") + none + shown + none
        show(page(image("two", "red")))
        val page = maximize(2)
        assertEquals("2 / 2", counter)

        for ((step, colour) in listOf("blue" to Color.BLUE, "red" to Color.RED).withIndex()) {
            edit("typing $step", page(none))
            until { fx { assertNotNull(open).kept } }
            assertEquals("2 / 2", counter)

            edit("typed $step", page(image("two", colour.first)))
            page.await(colour.second)
            assertEquals("2 / 2", counter)
            assertFalse(fx { assertNotNull(open).kept })
        }
    }

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP", "RELOAD"])
    fun `the view closes when its figure is gone`(update: LiveUpdate) {
        show(image("one", "red") + image("two", "blue"), update)
        maximize(1)
        edit("one", image("one", "red"))
        awaitClosed()
        assertEquals(listOf(view.webView, view.noticeView.node), fx { view.pages.children.toList() })
    }

    @Test
    fun `a diagram that fails keeps its last drawing and says so until it is drawn again`() {
        show(diagram("a", drawing("red")))
        val page = maximize()

        edit("one", diagram("b", BAD))
        runCatching { until { fx { assertNotNull(open).kept } } }
        assertEquals("Does not parse, showing the last drawing", fx { assertNotNull(open).message.text })
        page.await(Color.RED)

        // Being drawn anew it says nothing new.
        edit("two", diagram("c", "text"))
        awaitRefresh()
        assertTrue(fx { assertNotNull(open).kept })
        // Its place is followed all the same.
        edit("moved", image("new", "lime") + diagram("c", "text"))
        runCatching { until { counter == "2 / 2" } }
        assertEquals("2 / 2", counter)
        page.await(Color.RED)

        edit("three", image("new", "lime") + diagram("c", drawing("blue")))
        page.await(Color.BLUE)
        assertEquals("", fx { assertNotNull(open).message.text })
    }

    @Test
    fun `the message goes with the same drawing too, and with a step`() {
        show(diagram("a", drawing("red")) + image("two", "blue"))
        val page = maximize()
        edit("one", diagram("a", BAD) + image("two", "blue"))
        until { fx { assertNotNull(open).kept } }
        edit("two", diagram("a", drawing("red")) + image("two", "blue"))
        runCatching { until { !fx { assertNotNull(open).kept } } }
        assertFalse(fx { assertNotNull(open).kept })

        edit("three", diagram("a", BAD) + image("two", "blue"))
        until { fx { assertNotNull(open).kept } }
        fx { assertNotNull(open).nextButton.fire() }
        page.await(Color.BLUE)
        assertFalse(fx { assertNotNull(open).kept })
    }

    @Test
    fun `a diagram still being drawn after a whole load keeps the view open`() {
        show(diagram("a", drawing("red")), LiveUpdate.RELOAD)
        val page = maximize()

        edit("one", diagram("a", "text"))
        awaitRefresh()
        assertFalse(fx { assertNotNull(open, "still open").kept })
        page.await(Color.RED)

        document.script("document.getElementById('a').innerHTML = '${drawing("blue")}'; sluide.figuresChanged()")
        page.await(Color.BLUE)
    }

    @Test
    fun `a theme change shows the figure in the new colours, also one drawn again only later`() {
        show(diagram("a", drawing("red")))
        // As mermaid.js does: the old drawing stays in the page, drawn, until the new one is ready.
        document.script(
            "sluide.onThemeChange(function () { setTimeout(function () { document.querySelector('#a rect')" +
                ".setAttribute('fill', 'blue'); sluide.figuresChanged(); }, 400); })",
        )
        val page = maximize()
        fx { assertNotNull(open).zoom.actualSize() }

        fx { container.scene.preferences.colorScheme = ColorScheme.DARK }

        runCatching { until { page.script("getComputedStyle(document.body).backgroundColor") == "rgb(43, 43, 43)" } }
        assertEquals("rgb(43, 43, 43)", page.script("getComputedStyle(document.body).backgroundColor"))
        page.await(Color.BLUE)
        assertEquals(2000.0, page.width())

        // Opened in the dark it is dark before its page has painted.
        fx { view.figures.close() }
        fx { view.bridge.maximize(0) }
        val fill = fx { assertNotNull(open).webView.pageFill as Color }
        assertEquals(Color.web("#2b2b2b"), Color.color(fill.red, fill.green, fill.blue))
    }

    @Test
    fun `a page that stays light in a dark window is light maximized too`() {
        show(image("one", width = 100, height = 100)) { fake ->
            fake.classesOf = { listOf("always-light") }
            fake
        }
        fx { container.scene.preferences.colorScheme = ColorScheme.DARK }
        val page = maximize()
        assertEquals("rgb(255, 255, 255)", page.script("getComputedStyle(document.body).backgroundColor"))
    }

    @Test
    fun `many changes at once are followed once, none while nothing is maximized`() {
        show(image("one"))
        lists()
        fx { view.bridge.figuresChanged() }
        // No signal for what must not happen; longer than the pause that gathers changes.
        Thread.sleep(300)
        assertEquals(0, lists(), "closed")

        maximize()
        val before = lists()
        fx { repeat(20) { view.bridge.figuresChanged() } }
        until { lists() > before }
        // As above.
        Thread.sleep(300)
        assertEquals(before + 1, lists())
    }

    @Test
    fun `changes are gathered for as long as the view was told`() {
        show(image("one"), gathering = Duration.ofSeconds(2))
        maximize()
        val before = lists()
        fx { view.bridge.figuresChanged() }
        // No signal for what must not happen; longer than the default.
        Thread.sleep(300)
        assertEquals(before, lists())
    }

    @Test
    fun `the document's zoom is disabled while a figure is maximized`() {
        show(image("one"))
        val controls = fx { listOf(view.zoom.zoomInButton, view.zoom.actualSizeButton, view.zoom.compactNode) }
        assertEquals(listOf(false, false, false), controls.map { fx { it.isDisabled } })
        maximize()
        assertEquals(listOf(true, true, true), controls.map { fx { it.isDisabled } })
        fx { view.figures.close() }
        assertEquals(listOf(false, false, false), controls.map { fx { it.isDisabled } })
    }

    /** The fake with a heading `Top` on line 0. */
    private fun outlined(fake: FakeLivePreview) =
        object : Preview by fake {
            // Not together with an outline.
            override val folds = false
            override val copiesFormatted = false
            override val hasOutline = true

            override fun outline(text: String) = listOf(Heading(1, "Top", 0))
        }

    @ParameterizedTest
    @EnumSource(PreviewMode::class, names = ["PREVIEW", "SPLIT"])
    fun `a jump to a heading closes the view if only the preview shows`(mode: PreviewMode) {
        show(image("one"), mode = mode, wrap = ::outlined)
        maximize()
        fx { view.tocLink.navigateTo(Heading(1, "Top", 0)) }
        assertEquals(mode == PreviewMode.SPLIT, open != null)
        if (mode == PreviewMode.PREVIEW) assertTrue(fx { view.webView.isFocused })
    }

    @Test
    fun `it stays open through the modes, a save, a reload and a rename, and follows afterwards`() {
        show(diagram("a", drawing("red")))
        val page = maximize()
        val shown = open

        fx { view.mode.set(PreviewMode.SOURCE) }
        document.script("document.querySelector('#a rect').setAttribute('fill', 'blue')")
        // Not a change of size, which the page tells itself.
        fx { view.mode.set(PreviewMode.PREVIEW) }
        page.await(Color.BLUE)
        fx { view.mode.set(PreviewMode.SPLIT) }

        preview.appendix = diagram("a", drawing("lime"))
        fx {
            view.source.replaceText("saved")
            view.save()
        }
        page.await(Color.LIME)

        preview.appendix = diagram("a", drawing("red"))
        dir.resolve("a.prv").writeText("reloaded")
        fx { view.reload() }
        page.await(Color.RED)

        preview.appendix = diagram("a", drawing("blue"))
        fx { view.moved(dir.resolve("b.prv")) }
        page.await(Color.BLUE)
        assertSame(shown, open)
    }

    @Test
    fun `a stopped preview shows its notice, not the figure`() {
        show(image("one"))
        maximize()
        fx { view.stop("why") }
        assertNull(open)
        assertTrue(fx { view.noticeView.node.isVisible })
        // The blank page has nothing to maximize.
        fx { view.bridge.maximize(0) }
        assertNull(open)
    }

    @Test
    fun `a disposed view has closed its figure`() {
        show(image("one"))
        val shown = maximize()
        // As a closed tab: no longer in the scene.
        fx {
            container.children.clear()
            view.dispose()
        }
        assertNull(open)
        until { shown.script("document.images.length") == 0 }
    }

    @Test
    fun `a wiped view leaves nothing of its figure`() {
        show(image("one"))
        val page = maximize()
        val shown = assertNotNull(open)
        fx { view.wipe() }
        assertNull(open)
        assertNull(fx { shown.content })
        assertEquals(emptyList(), fx { view.figures.figures })
        until { page.script("document.images.length") == 0 }
        fx { shown.copy?.copy() }
        assertEquals("", fx { shown.copy?.message?.text }, "a copy has ended with it")
    }

    @Test
    fun `a closed view forgets the figures, and a change on its way opens nothing`() {
        show(image("one"))
        maximize()
        val before = lists()
        fx {
            view.bridge.figuresChanged()
            view.figures.close()
            // Closed already.
            view.figures.close()
        }
        assertEquals(emptyList(), fx { view.figures.figures })
        assertFalse(fx { view.figures.open.value })
        // No signal for what must not happen; longer than the pause that gathers changes.
        Thread.sleep(300)
        assertNull(open)
        assertEquals(before, lists(), "the document is not even asked")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a figure can be copied unless the content is confidential`(confidential: Boolean) {
        show(image("one"), confidential = confidential)
        maximize()
        assertEquals(confidential, fx { assertNotNull(open).copy } == null)
        fx { view.wipe() }
        assertNull(open)
    }

    @Test
    fun `a link in a maximized drawing opens as the document's do`() {
        show(
            diagram(
                "a",
                "<svg width=\"300\" height=\"200\"><a href=\"https://example.invalid/a\">" +
                    "<rect width=\"300\" height=\"200\"></rect></a></svg>",
            ),
        )
        val page = maximize()
        page.boxOf("svg").let { page.clickAt(it.x, it.y) }
        assertEquals(listOf(URI("https://example.invalid/a")), opened.toList())
    }
}
