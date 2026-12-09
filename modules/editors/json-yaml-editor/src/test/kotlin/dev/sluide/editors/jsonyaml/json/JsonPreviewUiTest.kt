package dev.sluide.editors.jsonyaml.json

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.sourceArea
import javafx.concurrent.Worker
import javafx.event.ActionEvent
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
 * The JSON preview in a [PreviewFileView]: the modes, the fold buttons and the folds kept. Needs a display, see
 * `uiTest`. It stands for all fold-tree previews (JSON, XML, YAML), which share the fold state, the fold buttons and
 * Copy Formatted; the XML and YAML classes only test what is specific to their format.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class JsonPreviewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private val text = """{"deps": {"a": 1, "b": [1, 2]}, "other": {"c": true}}"""

    private fun show(
        robot: FxRobot,
        name: String = "data.json",
        content: String = text,
    ): Pair<Path, PreviewFileView> {
        val file = dir.resolve(name).apply { writeText(content) }
        val view = WaitForAsyncUtils.asyncFx<PreviewFileView> { JsonFileViewer().open(file) as PreviewFileView }.get()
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
        assertEquals(4, view.open(), "root, deps, b and other are containers")
        robot.interact { view.focus() }
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get())
    }

    private val nested =
        """{"a": {"x": {"p": [1, 2, 3]}, "y": [{"q": 1}, {"r": 2}]}, "b": {"z": {"s": [1]}}, "c": [[1, 2], [3]]}"""

    /** The closed containers on screen that are taller than their summary line, with both heights; empty if none. */
    private fun PreviewFileView.gaps() =
        script(
            """
            (function () {
                var gaps = [];
                var closed = document.querySelectorAll('details[data-path]:not([open])');
                for (var i = 0; i < closed.length; i++) {
                    if (closed[i].getClientRects().length === 0) continue;
                    var height = closed[i].getBoundingClientRect().height;
                    var line = closed[i].firstElementChild.getBoundingClientRect().height;
                    var path = closed[i].getAttribute('data-path');
                    if (Math.abs(height - line) > 1) gaps.push(path + ': ' + height + ' > ' + line);
                }
                return gaps.join('; ');
            })()
            """.trimIndent(),
        )

    private fun PreviewFileView.clickSummary(path: String) =
        script("document.querySelector('details[data-path=\"$path\"] > summary').click()")

    @Test
    fun `containers opened by hand after Collapse All show their closed children one line each`(robot: FxRobot) {
        val (_, view) = show(robot, content = nested)

        robot.fire(".preview-collapse-all")
        view.clickSummary("")
        assertEquals(true, view.isOpen(""))
        assertEquals("", view.gaps())
        view.clickSummary("/a")
        assertEquals(true, view.isOpen("/a"))
        assertEquals("", view.gaps())
    }

    @Test
    fun `Collapse All after a container was closed by hand leaves its children one line each`(robot: FxRobot) {
        val (_, view) = show(robot, content = nested)
        view.clickSummary("/a")

        robot.fire(".preview-collapse-all")
        view.clickSummary("")
        view.clickSummary("/a")
        assertEquals(true, view.isOpen("/a"))
        assertEquals("", view.gaps())
    }

    @Test
    fun `a closed container stays closed when the source is saved`(robot: FxRobot) {
        val (file, view) = show(robot)
        view.script("document.querySelector('details[data-path=\"/deps\"]').open = false")
        assertEquals(false, view.isOpen("/deps"))

        robot.interact { view.sourceArea.replaceText(text.length - 1, text.length - 1, ", \"more\": {\"d\": 1}") }
        robot.interact { view.save() }
        awaitSaved(view)

        assertTrue(file.toFile().readText().contains("more"))
        assertEquals(1, view.script("document.querySelectorAll('details[data-path=\"/more\"]').length"))
        assertEquals(false, view.isOpen("/deps"))
        assertEquals(true, view.isOpen("/other"))
        assertEquals(true, view.isOpen("/more"))
        assertEquals(true, view.isOpen(""))
    }

    @Test
    fun `a closed container stays closed when the file is reloaded from disk`(robot: FxRobot) {
        val (file, view) = show(robot)
        view.script("document.querySelector('details[data-path=\"/deps\"]').open = false")

        file.writeText("""{"deps": {"a": 2}, "other": {"c": false}}""")
        robot.interact { view.reload() }
        awaitSaved(view)

        assertEquals(false, view.isOpen("/deps"))
        assertEquals(true, view.isOpen("/other"))
        assertEquals(true, view.script("document.body.textContent.indexOf('false') >= 0"), "the new text shows")
    }

    @Test
    fun `folds survive a save that is invalid, empty or cut off in between`(robot: FxRobot) {
        val (file, view) = show(robot)
        view.script("document.querySelector('details[data-path=\"/other\"]').open = false")

        // Invalid texts keep the last valid page with a notice, the empty text is a valid page of its own.
        for (broken in listOf("{\"deps\": [1,\n", "", "{\"deps\" 1}")) {
            robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, broken) }
            robot.interact { view.save() }
            awaitSaved(view, valid = broken.isEmpty())
        }
        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, text) }
        robot.interact { view.save() }
        awaitSaved(view)

        assertEquals(text, file.toFile().readText())
        assertEquals(false, view.isOpen("/other"))
        assertEquals(true, view.isOpen("/deps"))
    }

    @Test
    fun `a container missing from a valid save is forgotten and opens when it comes back`(robot: FxRobot) {
        val (_, view) = show(robot)
        view.script("document.querySelector('details[data-path=\"/other\"]').open = false")

        for (next in listOf("""{"deps": {"a": 1}}""", text)) {
            robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, next) }
            robot.interact { view.save() }
            awaitSaved(view)
        }

        assertEquals(true, view.isOpen("/other"))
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
    fun `Copy Formatted shows in Split and Preview but not in Source`(robot: FxRobot) {
        val (_, view) = show(robot)
        val copy = checkNotNull(view.copyFormatted)

        for ((mode, visible) in listOf(
            PreviewMode.SOURCE to false,
            PreviewMode.SPLIT to true,
            PreviewMode.PREVIEW to true,
        )) {
            robot.interact { view.mode.set(mode) }
            assertEquals(visible, WaitForAsyncUtils.asyncFx<Boolean> { copy.node.isVisible }.get(), mode.name)
            assertEquals(visible, WaitForAsyncUtils.asyncFx<Boolean> { copy.node.isManaged }.get(), mode.name)
        }
    }

    @Test
    fun `Copy Formatted puts the saved text formatted on the clipboard, without unsaved edits`(robot: FxRobot) {
        val (_, view) = show(robot)
        robot.interact { view.sourceArea.replaceText(1, 1, "\"unsaved\": 1, ") }
        assertTrue(view.dirty.get())

        setClipboard("MARKER")
        robot.fire(".preview-copy-formatted")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(
            "{\n  \"deps\": {\n    \"a\": 1,\n    \"b\": [\n      1,\n      2\n    ]\n  },\n" +
                "  \"other\": {\n    \"c\": true\n  }\n}\n",
            clipboardText(),
        )
        assertEquals("Copied", view.message())
    }

    @Test
    fun `Copy Formatted leaves the clipboard alone when the shown text is invalid`(robot: FxRobot) {
        // Opened invalid, the view shows the parser's page: a later invalid save would keep the last valid page (and
        // its text) instead, ADR 0209.
        val (_, view) = show(robot, content = "{\"a\" 1}")
        setClipboard("MARKER")

        robot.fire(".preview-copy-formatted")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals("MARKER", clipboardText())
        assertTrue(view.message().startsWith("Not copied: Line "), view.message())
    }

    @Test
    fun `the Copy Formatted message goes away when its pause ends and when the file is rendered again`(robot: FxRobot) {
        val (_, view) = show(robot)
        val copy = checkNotNull(view.copyFormatted)

        robot.fire(".preview-copy-formatted")
        assertEquals("Copied", view.message())
        robot.interact {
            // Ends the pause at once, as its end would.
            copy.pause.stop()
            copy.pause.onFinished.handle(ActionEvent())
        }
        assertEquals("", view.message())

        robot.fire(".preview-copy-formatted")
        assertEquals("Copied", view.message())
        robot.interact { view.sourceArea.replaceText(0, 0, " ") }
        robot.interact { view.save() }
        awaitSaved(view)
        assertEquals("", view.message())
    }

    /** The message of the banner of a generated file (e.g. a lock file) above the source, if it is shown. */
    private fun generatedMessage(robot: FxRobot): String? =
        robot
            .lookup(".generated-banner .label")
            .queryAllAs(Label::class.java)
            .singleOrNull()
            ?.text

    @Test
    fun `Pipfile lock opens as a JSON preview whose source has the banner`(robot: FxRobot) {
        val (_, view) = show(robot, "Pipfile.lock", "{\"_meta\": {}}\n")

        assertEquals(
            "Pipfile.lock is generated by Pipenv from Pipfile; change the source and run \"pipenv lock\" instead of " +
                "editing this one.",
            generatedMessage(robot),
        )
        assertTrue("property" in view.sourceArea.getStyleOfChar(2))
    }

    // ---- live preview (ADR 0209): the page follows the editor's text in place

    private fun showLive(
        robot: FxRobot,
        content: String = text,
    ): PreviewFileView {
        val file = dir.resolve("live.json").apply { writeText(content) }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(file, CoreHighlighters.json, JsonPreview, liveFloor = Duration.ofMillis(50))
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

        robot.edit(view, """{"deps": {"a": 1, "b": [1, 2]}, "other": {"c": true}, "added": "zzz"}""")
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")

        assertEquals("kept", view.mark(), "the page was morphed, not loaded again")
    }

    @Test
    fun `live - a closed fold stays closed after an edit elsewhere`(robot: FxRobot) {
        val view = showLive(robot)
        view.script("document.querySelector('details[data-path=\"/deps\"]').open = false")

        robot.edit(view, """{"deps": {"a": 1, "b": [1, 2]}, "other": {"c": true}, "added": "zzz"}""")
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")

        assertEquals(false, view.isOpen("/deps"))
        assertEquals(true, view.isOpen("/other"))
        assertEquals("kept", view.mark())
    }

    @Test
    fun `live - a text that does not parse keeps the page with a notice, a valid text hides it`(robot: FxRobot) {
        val view = showLive(robot)
        val before = view.script("document.querySelector('.fold-tree').innerHTML")

        robot.edit(view, """{"deps": {"a": 1, "b": [1, 2]""")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }

        assertTrue(view.problemNotice()!!.startsWith("Showing the last valid text — "), view.problemNotice())
        assertEquals(before, view.script("document.querySelector('.fold-tree').innerHTML"), "the last valid page stays")
        assertEquals(null, view.script("document.querySelector('.fold-error')"))

        robot.edit(view, """{"deps": {"a": 1, "b": [1, 2]}, "other": {"c": true}, "added": "zzz"}""")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() == null }
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")
        assertEquals("kept", view.mark())
    }

    @Test
    fun `live - a container inserted before a closed fold opens, the fold stays closed`(robot: FxRobot) {
        val view = showLive(robot)
        view.script("document.querySelector('details[data-path=\"/deps\"]').open = false")

        robot.edit(view, text.replace("\"deps\"", "\"n\": {\"z\": 0}, \"deps\""))
        view.awaitPage("document.querySelector('details[data-path=\"/n\"]') !== null")

        assertEquals(true, view.isOpen("/n"))
        assertEquals(false, view.isOpen("/deps"))
        assertEquals(true, view.isOpen("/other"))
    }

    @Test
    fun `load shows the page of the text it is given and keeps the folds of the page shown`(robot: FxRobot) {
        // A MORPH preview is never loaded by the view, so its load is driven here, on a bare WebView.
        val web = WaitForAsyncUtils.asyncFx<WebView> { WebView() }.get()
        robot.interact { container.children.setAll(web) }
        val file = dir.resolve("data.json")
        val preview = JsonPreview

        fun script(code: String) = WaitForAsyncUtils.asyncFx<Any?> { web.engine.executeScript(code) }.get()
        robot.interact { preview.load(web.engine, file, text, false, dir) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            script("document.querySelector('details[data-path=\"/deps\"]') !== null") == true
        }
        script("document.querySelector('details[data-path=\"/deps\"]').open = false")

        robot.interact { preview.load(web.engine, file, text.replace("true", "\"zzz\""), true, dir) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            script("document.body.textContent.indexOf('zzz') >= 0") ==
                true
        }
        assertEquals(
            false,
            script("document.querySelector('details[data-path=\"/deps\"]').open"),
            "the fold stays closed",
        )
        assertEquals(true, script("document.body.classList.contains('dark')"), "the colours asked for")
    }
}
