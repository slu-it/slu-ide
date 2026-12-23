package dev.sluide.editors.preview

import javafx.concurrent.Worker
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which copy keys a page gets. Needs a display: the selection is WebKit's. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class CopyKeysUiTest {
    private val container = StackPane()
    private lateinit var webView: WebView

    @Start
    fun start(stage: Stage) {
        webView = WebView().apply { guardCopyKeys() }
        container.children.setAll(webView)
        stage.scene = Scene(container, 600.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun load() {
        // A page in a window without the focus has none either, and says so.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { container.scene.window.isFocused } }
        fx { webView.engine.loadContent(PAGE) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx {
                webView.engine.loadWorker.state == Worker.State.SUCCEEDED &&
                    webView.engine.executeScript(LOADED) == true
            }
        }
    }

    private fun gets(
        key: KeyCode,
        control: Boolean = true,
        shift: Boolean = false,
        meta: Boolean = false,
    ) = fx { webView.wouldGet(KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, shift, control, false, meta)) }

    /**
     * What the page can be in when a key comes: after [script] and a click in the middle of the element [clicked]. Tried
     * without the guard (JavaFX 27, Linux), WebKit's own copy ends the process or empties the clipboard in nearly all; a
     * caret in a field does no harm.
     */
    enum class Without(
        val script: String,
        val clicked: String? = null,
    ) {
        NO_SELECTION(""),
        A_FOCUSED_BUTTON("b.focus()"),
        A_CARET("getSelection().collapse(p.firstChild, 2)"),
        A_CARET_IN_A_FIELD("t.focus(); t.setSelectionRange(1, 1)"),
        UNSELECTABLE_TEXT("p.style.webkitUserSelect = 'none'; getSelection().selectAllChildren(p)"),
        AN_UNSELECTABLE_IMAGE("i.style.webkitUserSelect = 'none'; $SELECT_IMAGE"),
        A_HIDDEN_IMAGE("$SELECT_IMAGE; i.style.display = 'none'"),
        AN_INVISIBLE_IMAGE("$SELECT_IMAGE; i.style.visibility = 'hidden'"),
        A_CARET_AT_AN_IMAGE("getSelection().collapse(i, 0)"),

        /** The selection of another frame than the focused one does not count. */
        A_FOCUSED_FRAME_BESIDE_A_SELECTION("$SELECT_TEXT; f.contentWindow.focus()"),
        A_SELECTION_IN_A_FRAME_LEFT("f.focus(); $SELECT_IN_FRAME", "i"),

        /** A page of another origin and an embedded one do not say what is selected in them. */
        A_CLICKED_FOREIGN_FRAME(SELECT_TEXT, "x"),
        A_CLICKED_EMBEDDED_DRAWING(SELECT_TEXT, "m"),
        A_CLICKED_FRAME_IN_A_SHADOW_ROOT(SELECT_TEXT, "h"),

        /** The page's scripts have a `getSelection` of their own. */
        A_FUNCTION_OF_THE_PAGE(
            "window.getSelection = document.getSelection = function () { return {type: 'Range', isCollapsed: false} }",
        ),
        A_BROKEN_PAGE("Document.prototype.getSelection = function () { throw new Error() }"),
    }

    private fun click(element: String) {
        val (x, y) =
            listOf("left + r.width / 2", "top + r.height / 2").map {
                fx {
                    webView.engine.executeScript(
                        "var r = $element.getBoundingClientRect(); r.$it",
                    ) as Number
                }.toDouble()
            }
        fx {
            webView.fireMouseAt(MouseEvent.MOUSE_PRESSED, x, y, MouseButton.PRIMARY, 1)
            webView.fireMouseAt(MouseEvent.MOUSE_RELEASED, x, y, MouseButton.PRIMARY, 1)
            webView.fireMouseAt(MouseEvent.MOUSE_CLICKED, x, y, MouseButton.PRIMARY, 1)
        }
    }

    @ParameterizedTest
    @EnumSource
    fun `without a selection the page gets no copy key`(state: Without) {
        load()
        fx { webView.engine.executeScript(state.script) }
        state.clicked?.let(::click)

        assertFalse(gets(KeyCode.C), "C")
        assertFalse(gets(KeyCode.INSERT), "Insert")
        assertFalse(gets(KeyCode.C, control = false, meta = true), "C with Command")
        assertFalse(gets(KeyCode.INSERT, control = false, meta = true), "Insert with Command")
    }

    @Test
    fun `a view that has loaded nothing gets no copy key`() {
        assertFalse(gets(KeyCode.C))
    }

    enum class Selection(
        val script: String,
        val copied: (Clipboard) -> String?,
        val expected: String,
    ) {
        TEXT(SELECT_TEXT, { it.string }, "Hello world"),
        TEXT_WITH_SCRIPTS_OFF(SELECT_TEXT, { it.string }, "Hello world"),
        FIELD("t.focus(); t.select()", { it.string }, "field"),
        FRAME(SELECT_IN_FRAME, { it.string }, "Inner"),
        FRAME_IN_A_SHADOW_ROOT(
            "var g = h.shadowRoot.querySelector('iframe'); g.contentWindow.focus(); " +
                "g.contentWindow.getSelection().selectAllChildren(g.contentDocument.body)",
            { it.string },
            "Shadow",
        ),

        /** The page has no range for it. */
        TEXT_INTO_A_SHADOW_ROOT(
            "getSelection().setBaseAndExtent(p.firstChild, 6, h.shadowRoot.querySelector('b').firstChild, 4)",
            { it.string?.take(5) },
            "world",
        ),

        /** No text is selected with it. */
        IMAGE(SELECT_IMAGE, { if ("<img" in it.html.orEmpty()) "image" else null }, "image"),
    }

    @ParameterizedTest
    @EnumSource
    fun `what is selected is copied`(selection: Selection) {
        load()
        fx {
            webView.engine.executeScript(selection.script)
            webView.engine.isJavaScriptEnabled = selection != Selection.TEXT_WITH_SCRIPTS_OFF
        }
        for (key in listOf(KeyCode.C, KeyCode.INSERT)) {
            assertTrue(gets(key), "$key")
            fx {
                val clipboard = Clipboard.getSystemClipboard()
                clipboard.setContent(ClipboardContent().apply { putString("before") })
                Event.fireEvent(webView, keyPress(key))
                // Whether WebKit copies at Insert on macOS is not known.
                if (key == KeyCode.C || !onMac) {
                    assertEquals(selection.expected, selection.copied(clipboard)?.trim(), "$key")
                }
            }
        }
    }

    @Test
    fun `the page gets every other key`() {
        load()

        assertTrue(gets(KeyCode.C, control = false), "C alone")
        assertTrue(gets(KeyCode.C, shift = true), "C with Shift too")
        assertTrue(gets(KeyCode.A), "A")
    }

    private companion object {
        const val PNG =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ" +
                "AAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
        const val PAGE =
            "<p id=p>Hello world</p><img id=i width=50 height=50 src='$PNG'>" +
                "<input id=t value=field><button id=b>B</button><br>" +
                "<iframe id=f width=100 height=100 srcdoc='<p>Inner</p>'></iframe>" +
                "<iframe id=x width=100 height=100 sandbox srcdoc='<p>Foreign</p>'></iframe>" +
                "<embed id=m width=100 height=100 type='image/svg+xml' src='data:image/svg+xml," +
                "<svg xmlns=%22http://www.w3.org/2000/svg%22><rect width=%2290%22 height=%2290%22/></svg>'>" +
                "<div id=h style='display:inline-block'><template shadowrootmode=open><b>Bold</b>" +
                "<iframe width=100 height=100 srcdoc='<p>Shadow</p>'></iframe></template></div>"

        /** A page is there before its frames are. */
        const val LOADED =
            "[window.f, window.h && h.shadowRoot && h.shadowRoot.querySelector('iframe')].every(function (frame) { " +
                "return !!frame && !!frame.contentDocument.querySelector('p') })"

        const val SELECT_TEXT = "getSelection().selectAllChildren(p)"
        const val SELECT_IN_FRAME =
            "f.contentWindow.focus(); f.contentWindow.getSelection().selectAllChildren(f.contentDocument.body)"
        const val SELECT_IMAGE =
            "var r = document.createRange(); r.selectNode(i); getSelection().removeAllRanges(); getSelection().addRange(r)"

        val onMac = System.getProperty("os.name").startsWith("Mac")
    }
}
