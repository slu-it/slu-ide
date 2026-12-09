package dev.sluide.editors.xml

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.sourceArea
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The XML preview in a [PreviewFileView]: the modes, the fold buttons and the folds kept. Needs a display, see
 * `uiTest`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class XmlPreviewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private val text =
        """
        <project>
          <deps><a>1</a><b><x>1</x></b></deps>
          <other><c>true</c></other>
        </project>
        """.trimIndent()

    private val deps = "/project[1]/deps[1]"
    private val other = "/project[1]/other[1]"

    private fun show(
        robot: FxRobot,
        name: String = "data.xml",
        content: String = text,
    ): Pair<Path, PreviewFileView> {
        val file = dir.resolve(name).apply { writeText(content) }
        val view = WaitForAsyncUtils.asyncFx<PreviewFileView> { XmlFileViewer().open(file) as PreviewFileView }.get()
        robot.interact { container.children.setAll(view.node) }
        // The page loads even while the preview is hidden.
        awaitLoaded(view)
        return file to view
    }

    private fun awaitLoaded(view: PreviewFileView) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }.get()
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    /**
     * Waits until the page shows what a save or reload made of the editor's text: its text is the one shown and no
     * notice is up ([valid]), or the notice of the last valid page is up. A morphed page has no load to wait for.
     */
    private fun awaitSaved(
        view: PreviewFileView,
        valid: Boolean = true,
    ) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            val shown = WaitForAsyncUtils.asyncFx<Boolean> { view.shownText == view.source.text }.get()
            if (valid) shown && view.problemNotice() == null else view.problemNotice() != null
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun PreviewFileView.script(code: String): Any? =
        WaitForAsyncUtils.asyncFx<Any?> { webView.engine.executeScript(code) }.get()

    private fun PreviewFileView.open() = script("document.querySelectorAll('details[open]').length")

    private fun PreviewFileView.isOpen(path: String) =
        script("document.querySelector('details[data-path=\"$path\"]').open")

    private fun FxRobot.fire(styleClass: String) = interact { lookup(styleClass).queryAs(Button::class.java).fire() }

    @Test
    fun `opens in split with the page and the fold buttons, the source focused`(robot: FxRobot) {
        val (_, view) = show(robot)
        val folds = checkNotNull(view.folds)

        assertEquals(PreviewMode.SPLIT, view.mode.get())
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { folds.node.isVisible }.get())
        assertEquals(4, view.open(), "project, deps, b and other are elements with children")
        robot.interact { view.focus() }
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get())
    }

    @Test
    fun `a closed element stays closed when the source is saved`(robot: FxRobot) {
        val (file, view) = show(robot)
        view.script("document.querySelector('details[data-path=\"$deps\"]').open = false")
        assertEquals(false, view.isOpen(deps))

        val end = text.indexOf("</project>")
        robot.interact { view.sourceArea.replaceText(end, end, "<more><d>1</d></more>\n") }
        robot.interact { view.save() }
        awaitSaved(view)

        assertTrue(file.toFile().readText().contains("more"))
        assertEquals(1, view.script("document.querySelectorAll('details[data-path=\"/project[1]/more[1]\"]').length"))
        assertEquals(false, view.isOpen(deps))
        assertEquals(true, view.isOpen(other))
        assertEquals(true, view.isOpen("/project[1]/more[1]"))
        assertEquals(true, view.isOpen("/project[1]"))
    }

    private fun clipboardText(): String? =
        WaitForAsyncUtils
            .asyncFx<String?> {
                Clipboard.getSystemClipboard().string
            }.get()

    private fun setClipboard(text: String) =
        WaitForAsyncUtils
            .asyncFx {
                Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString(text) })
            }.get()

    private fun PreviewFileView.message() =
        WaitForAsyncUtils
            .asyncFx<String> {
                checkNotNull(copyFormatted).message.text
            }.get()

    @Test
    fun `Copy Formatted puts the saved text formatted on the clipboard, without unsaved edits`(robot: FxRobot) {
        val (_, view) = show(robot)
        robot.interact { view.sourceArea.replaceText(0, 0, "<!-- unsaved -->\n") }
        assertTrue(view.dirty.get())

        setClipboard("MARKER")
        robot.fire(".preview-copy-formatted")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(
            "<project>\n  <deps>\n    <a>1</a>\n    <b>\n      <x>1</x>\n    </b>\n  </deps>\n" +
                "  <other>\n    <c>true</c>\n  </other>\n</project>\n",
            clipboardText(),
        )
        assertEquals("Copied", view.message())
    }

    // ---- live preview (ADR 0209): the page follows the editor's text in place

    private fun showLive(
        robot: FxRobot,
        content: String = text,
    ): PreviewFileView {
        val file = dir.resolve("live.xml").apply { writeText(content) }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(file, CoreHighlighters.xml, XmlPreview, liveFloor = Duration.ofMillis(50))
                }.get()
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        awaitLoaded(view)
        view.script("window.__mark = 'kept'")
        return view
    }

    private fun PreviewFileView.awaitPage(code: String) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { script(code) == true }

    private fun PreviewFileView.mark() = script("window.__mark")

    /** The notice above the page of a text that does not parse, or null while it is hidden. */
    private fun PreviewFileView.problemNotice(): String? =
        WaitForAsyncUtils
            .asyncFx<String?> {
                val banner = node.lookup(".preview-problem")
                if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
            }.get()

    private fun FxRobot.edit(
        view: PreviewFileView,
        content: String,
    ) = interact { view.sourceArea.replaceText(0, view.sourceArea.length, content) }

    @Test
    fun `live - an edit updates the page in place, not by loading it again`(robot: FxRobot) {
        val view = showLive(robot)

        robot.edit(view, text.replace("<c>true</c>", "<c>zzz</c>"))
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")

        assertEquals("kept", view.mark(), "the page was morphed, not loaded again")
    }

    @Test
    fun `live - a closed fold stays closed after an edit elsewhere`(robot: FxRobot) {
        val view = showLive(robot)
        view.script("document.querySelector('details[data-path=\"/project[1]/deps[1]\"]').open = false")

        robot.edit(view, text.replace("<c>true</c>", "<c>zzz</c>"))
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")

        assertEquals(false, view.isOpen("/project[1]/deps[1]"))
        assertEquals(true, view.isOpen("/project[1]/other[1]"))
        assertEquals("kept", view.mark())
    }

    @Test
    fun `live - a text that does not parse keeps the page with a notice, a valid text hides it`(robot: FxRobot) {
        val view = showLive(robot)
        val before = view.script("document.querySelector('.fold-tree').innerHTML")

        robot.edit(view, "<project><deps>")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }

        assertTrue(view.problemNotice()!!.startsWith("Showing the last valid text — "), view.problemNotice())
        assertEquals(before, view.script("document.querySelector('.fold-tree').innerHTML"), "the last valid page stays")
        assertEquals(null, view.script("document.querySelector('.fold-error')"))

        robot.edit(view, text.replace("<c>true</c>", "<c>zzz</c>"))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() == null }
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")
        assertEquals("kept", view.mark())
    }

    @Test
    fun `live - an element inserted before a closed fold opens, the fold stays closed`(robot: FxRobot) {
        val view = showLive(robot)
        view.script("document.querySelector('details[data-path=\"$deps\"]').open = false")

        robot.edit(view, text.replace("<deps>", "<x><y>1</y></x><deps>"))
        view.awaitPage("document.querySelector('details[data-path=\"/project[1]/x[1]\"]') !== null")

        assertEquals(true, view.isOpen("/project[1]/x[1]"))
        assertEquals(false, view.isOpen(deps))
        assertEquals(true, view.isOpen(other))
    }

    @Test
    fun `load shows the page of the text it is given and keeps the folds of the page shown`(robot: FxRobot) {
        // A MORPH preview is never loaded by the view, so its load is driven here, on a bare WebView.
        val web = WaitForAsyncUtils.asyncFx<WebView> { WebView() }.get()
        robot.interact { container.children.setAll(web) }
        val file = dir.resolve("data.xml")
        val preview = XmlPreview

        fun script(code: String) = WaitForAsyncUtils.asyncFx<Any?> { web.engine.executeScript(code) }.get()
        robot.interact { preview.load(web.engine, file, text, false, dir) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            script("document.querySelector('details[data-path=\"/project[1]/deps[1]\"]') !== null") == true
        }
        script("document.querySelector('details[data-path=\"/project[1]/deps[1]\"]').open = false")

        robot.interact { preview.load(web.engine, file, text.replace("true", "zzz"), true, dir) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            script("document.body.textContent.indexOf('zzz') >= 0") ==
                true
        }
        assertEquals(
            false,
            script("document.querySelector('details[data-path=\"/project[1]/deps[1]\"]').open"),
            "the fold stays closed",
        )
        assertEquals(true, script("document.body.classList.contains('dark')"), "the colours asked for")
    }
}
