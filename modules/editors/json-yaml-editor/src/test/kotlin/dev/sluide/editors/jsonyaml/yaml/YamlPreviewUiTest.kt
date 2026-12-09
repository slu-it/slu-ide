package dev.sluide.editors.jsonyaml.yaml

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.sourceArea
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ToggleButton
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
 * The YAML preview in a [PreviewFileView]: the modes, the fold buttons and the folds kept. Needs a display, see
 * `uiTest`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class YamlPreviewUiTest {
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
        name: web
        spec:
          ports: [80, 443]
          env:
            A: 1
            B: 2
        other:
          - x
        """.trimIndent() + "\n"

    private val spec = "/0/spec"
    private val other = "/0/other"

    private fun show(
        robot: FxRobot,
        name: String = "data.yaml",
        content: String = text,
    ): Pair<Path, PreviewFileView> {
        val file = dir.resolve(name).apply { writeText(content) }
        val view = WaitForAsyncUtils.asyncFx<PreviewFileView> { YamlFileViewer().open(file) as PreviewFileView }.get()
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

    private fun PreviewFileView.save(
        content: String,
        robot: FxRobot,
    ) {
        robot.interact { sourceArea.replaceText(0, sourceArea.length, content) }
        robot.interact { save() }
        awaitSaved(this)
    }

    private fun PreviewFileView.close(path: String) =
        script("document.querySelector('details[data-path=\"$path\"]').open = false")

    @Test
    fun `opens in split with the source focused and a details per non-empty collection`(robot: FxRobot) {
        val (_, view) = show(robot, "data.yaml")
        val folds = checkNotNull(view.folds)

        assertEquals(PreviewMode.SPLIT, view.mode.get())
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { folds.node.isVisible }.get())
        assertEquals(4, view.open(), "spec, ports, env and other are non-empty collections")
        robot.interact { view.focus() }
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get())
    }

    @Test
    fun `clicking a node folds it and clicking again opens it`(robot: FxRobot) {
        val (_, view) = show(robot)

        view.clickSummary(spec)
        assertEquals(false, view.isOpen(spec))
        assertEquals(true, view.isOpen(other))
        view.clickSummary(spec)
        assertEquals(true, view.isOpen(spec))
    }

    private fun PreviewFileView.clickSummary(path: String) =
        script("document.querySelector('details[data-path=\"$path\"] > summary').click()")

    @Test
    fun `a closed node stays closed when the source is saved`(robot: FxRobot) {
        val (file, view) = show(robot)
        view.close(spec)

        view.save(text + "more:\n  - k: 1\n", robot)

        assertTrue(file.toFile().readText().contains("more"))
        assertEquals(false, view.isOpen(spec))
        assertEquals(true, view.isOpen(other))
        assertEquals(true, view.isOpen("/0/more"), "a new node opens")
    }

    private fun clipboardText(): String? =
        WaitForAsyncUtils.asyncFx<String?> { Clipboard.getSystemClipboard().string }.get()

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
        robot.interact { view.sourceArea.replaceText(0, 0, "# unsaved\n") }
        assertTrue(view.dirty.get())

        setClipboard("MARKER")
        robot.fire(".preview-copy-formatted")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(
            "name: web\nspec:\n  ports:\n    - 80\n    - 443\n  env:\n    A: 1\n    B: 2\nother:\n  - x\n",
            clipboardText(),
        )
        assertEquals("Copied", view.message())
    }

    private val anchors = "a: &a\n  k: [1]\nb: *a\nc:\n  <<: *a\n"

    private fun FxRobot.toggleResolved() =
        interact { lookup(".preview-toggle").queryAs(ToggleButton::class.java).fire() }

    private fun PreviewFileView.awaitScript(code: String) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { script(code) == true }

    private fun PreviewFileView.copiedRows() = script("document.querySelectorAll('.copied').length")

    @Test
    fun `the Resolved toggle is off on open, follows Copy Formatted and shows only with the preview`(robot: FxRobot) {
        val (_, view) = show(robot)
        val toggle = robot.lookup(".preview-toggle").queryAs(ToggleButton::class.java)
        robot.interact { view.focus() }

        assertEquals("Resolved", toggle.text)
        assertEquals("Show aliases and << merges expanded", toggle.tooltip.text)
        assertEquals(false, toggle.isSelected)
        assertEquals(false, toggle.isFocusTraversable)
        val copy = checkNotNull(view.copyFormatted).node
        val form =
            WaitForAsyncUtils
                .asyncFx<List<javafx.scene.Node>> { toggle.parent.childrenUnmodifiable.toList() }
                .get()
        assertEquals(form.indexOf(copy) + 1, form.indexOf(toggle), "right after Copy Formatted, in one group")
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { toggle.isVisible }.get())
        // The fold buttons and Copy Formatted show with the toggle while the preview does.
        for (node in listOf(checkNotNull(view.folds).node, checkNotNull(view.copyFormatted).node)) {
            assertEquals(true, WaitForAsyncUtils.asyncFx<Boolean> { node.isVisible }.get())
        }
        robot.interact { toggle.fire() }
        // A fired toggle moves no focus itself; what keeps a click from taking it is that it is not focus traversable.
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get())
        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        assertEquals(false, WaitForAsyncUtils.asyncFx<Boolean> { toggle.isVisible }.get())
        assertEquals(false, WaitForAsyncUtils.asyncFx<Boolean> { toggle.isManaged }.get())
        // Like the toggle, the fold buttons and Copy Formatted before it leave the toolbar in Source.
        for (node in listOf(checkNotNull(view.folds).node, checkNotNull(view.copyFormatted).node)) {
            assertEquals(false, WaitForAsyncUtils.asyncFx<Boolean> { node.isVisible }.get())
            assertEquals(false, WaitForAsyncUtils.asyncFx<Boolean> { node.isManaged }.get())
        }
    }

    @Test
    fun `each view has its own Resolved toggle`(robot: FxRobot) {
        val (_, first) = show(robot, "one.yaml", anchors)
        robot.toggleResolved()
        first.awaitScript("document.querySelectorAll('.copied').length > 0")
        val (_, second) = show(robot, "two.yaml", anchors)

        assertEquals(0, second.copiedRows())
    }

    @Test
    fun `clicking Resolved renders the expansion, its copies dimmer and their notes small`(robot: FxRobot) {
        val (_, view) = show(robot, content = anchors)
        assertEquals(0, view.copiedRows())

        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")

        val rowOpacity = view.script("getComputedStyle(document.querySelector('div.copied')).opacity")
        val written =
            view.script(
                "getComputedStyle(document.querySelector('.fold-tree div:not(.copied):not(.children)')).opacity",
            )
        val noteSize = view.script("parseFloat(getComputedStyle(document.querySelector('span.from')).fontSize)")
        val rowSize = view.script("parseFloat(getComputedStyle(document.querySelector('.fold-tree div')).fontSize)")
        assertEquals("0.6", rowOpacity)
        assertEquals("1", written)
        assertTrue((noteSize as Number).toDouble() < (rowSize as Number).toDouble(), "$noteSize < $rowSize")
        assertEquals("from *a", view.script("document.querySelector('span.from').textContent"))
    }

    @Test
    fun `a fold closed in the resolved page stays closed when the source is saved`(robot: FxRobot) {
        val (_, view) = show(robot, content = anchors)
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")
        view.close("/0/b/~2k")

        view.save(anchors + "d: 1\n", robot)

        assertEquals(false, view.isOpen("/0/b/~2k"))
        assertEquals(true, view.isOpen("/0/c/~2k"))
        assertTrue(view.copiedRows() as Int > 0, "still resolved")
    }

    @Test
    fun `toggling back shows the written page with its own folds`(robot: FxRobot) {
        val (_, view) = show(robot, content = anchors)
        view.close("/0/a")
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")
        assertEquals(true, view.isOpen("/0/a"), "the resolved page starts with its own folds")
        view.close("/0/b/~2k")

        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length == 0")
        assertEquals(false, view.isOpen("/0/a"))
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")

        assertEquals(false, view.isOpen("/0/b/~2k"))
        assertEquals(true, view.isOpen("/0/a"))
    }

    @Test
    fun `Copy Formatted with Resolved on copies the file as written`(robot: FxRobot) {
        val (_, view) = show(robot, content = anchors)
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")

        setClipboard("MARKER")
        robot.fire(".preview-copy-formatted")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals("a: &a\n  k:\n    - 1\nb: *a\nc:\n  <<: *a\n", clipboardText())
    }

    @Test
    fun `the page offers no node to a right-click on a copied row, and one on a written row`(robot: FxRobot) {
        val (_, view) = show(robot, content = anchors)
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")

        fun offsetAt(selector: String) =
            view.script(
                "(function(){var r=document.querySelector('$selector').getBoundingClientRect();" +
                    "return sluide.nodeOffsetAt(r.left + 20, r.top + r.height / 2);})()",
            )

        assertEquals(-1, offsetAt("div.copied"))
        assertEquals(-1, offsetAt("details.copied > summary"))
        assertEquals(text(anchors, "b: *a"), offsetAt("details[data-path=\"/0/b\"] > summary"))
    }

    @Test
    fun `a right-click in the gap of a copied fold offers the written fold around it, never the copy`(robot: FxRobot) {
        val (_, view) = show(robot, content = anchors)
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")

        // The left padding of the children of the copied fold under `c:`, where no row is.
        val offset =
            view.script(
                "(function(){var gap=document.querySelector('details[data-path=\"/0/c/~2k\"] > div.children');" +
                    "var r=gap.getBoundingClientRect();return sluide.nodeOffsetAt(r.left + 2, r.top + r.height / 2);})()",
            )

        assertEquals(anchors.indexOf("c:"), offset)
    }

    @Test
    fun `a written entry under a merged first entry of its item still has its node, the merged row has none`(
        robot: FxRobot,
    ) {
        val content = "b: &b {k: 1}\nl:\n  - <<: *b\n    name: n\n"
        val (_, view) = show(robot, content = content)
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")

        fun offsetAtRow(start: String) =
            view.script(
                "(function(){var rows=document.querySelectorAll('.fold-tree summary, .fold-tree div:not(.children)');" +
                    "for(var i=0;i<rows.length;i++){if(rows[i].textContent.trim().indexOf('$start')===0){" +
                    "var r=rows[i].getBoundingClientRect();" +
                    "return sluide.nodeOffsetAt(r.left + 20, r.top + r.height / 2);}}return -2;})()",
            )

        assertEquals(-1, offsetAtRow("- k: 1"))
        assertEquals(content.indexOf("name"), offsetAtRow("name: n"))
    }

    private fun text(
        whole: String,
        at: String,
    ) = whole.indexOf(at)

    // ---- live preview (ADR 0209): the page follows the editor's text in place

    private fun showLive(
        robot: FxRobot,
        content: String = text,
    ): PreviewFileView {
        val file = dir.resolve("live.yaml").apply { writeText(content) }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(file, CoreHighlighters.yaml, YamlPreview(), liveFloor = Duration.ofMillis(50))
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

        robot.edit(view, text.replace("x", "zzz"))
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")

        assertEquals("kept", view.mark(), "the page was morphed, not loaded again")
    }

    @Test
    fun `live - a closed fold stays closed after an edit elsewhere`(robot: FxRobot) {
        val view = showLive(robot)
        view.script("document.querySelector('details[data-path=\"/0/spec\"]').open = false")

        robot.edit(view, text.replace("x", "zzz"))
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")

        assertEquals(false, view.isOpen("/0/spec"))
        assertEquals(true, view.isOpen("/0/other"))
        assertEquals("kept", view.mark())
    }

    @Test
    fun `live - a text that does not parse keeps the page with a notice, a valid text hides it`(robot: FxRobot) {
        val view = showLive(robot)
        val before = view.script("document.querySelector('.fold-tree').innerHTML")

        robot.edit(view, "a: [1, 2\n")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }

        assertTrue(view.problemNotice()!!.startsWith("Showing the last valid text — "), view.problemNotice())
        assertEquals(before, view.script("document.querySelector('.fold-tree').innerHTML"), "the last valid page stays")
        assertEquals(null, view.script("document.querySelector('.fold-error')"))

        robot.edit(view, text.replace("x", "zzz"))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() == null }
        view.awaitPage("document.body.textContent.indexOf('zzz') >= 0")
        assertEquals("kept", view.mark())
    }

    @Test
    fun `live - with Resolved on the page that follows an edit is resolved`(robot: FxRobot) {
        val view = showLive(robot, "a: &x\n  k: 1\nb: *x\n")
        robot.toggleResolved()
        view.awaitScript("document.querySelectorAll('.copied').length > 0")
        val copied = view.copiedRows() as Int
        view.script("window.__mark = 'kept'")

        robot.edit(view, "a: &x\n  k: 1\nb: *x\nc: *x\n")
        view.awaitScript("document.querySelectorAll('.copied').length > $copied")

        assertEquals("kept", view.mark(), "morphed in place")
    }

    @Test
    fun `load shows the page of the text it is given and keeps the folds of the page shown`(robot: FxRobot) {
        // A MORPH preview is never loaded by the view, so its load is driven here, on a bare WebView.
        val web = WaitForAsyncUtils.asyncFx<WebView> { WebView() }.get()
        robot.interact { container.children.setAll(web) }
        val file = dir.resolve("data.yaml")
        val preview = YamlPreview()

        fun script(code: String) = WaitForAsyncUtils.asyncFx<Any?> { web.engine.executeScript(code) }.get()
        robot.interact { preview.load(web.engine, file, text, false, dir) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            script("document.querySelector('details[data-path=\"/0/spec\"]') !== null") == true
        }
        script("document.querySelector('details[data-path=\"/0/spec\"]').open = false")

        robot.interact { preview.load(web.engine, file, text.replace("x", "zzz"), true, dir) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            script("document.body.textContent.indexOf('zzz') >= 0") ==
                true
        }
        assertEquals(
            false,
            script("document.querySelector('details[data-path=\"/0/spec\"]').open"),
            "the fold stays closed",
        )
        assertEquals(true, script("document.body.classList.contains('dark')"), "the colours asked for")
    }
}
