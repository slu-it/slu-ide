package dev.sluide.editors.intelligence

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.fileviewers.languages.PythonFileViewer
import javafx.event.Event
import javafx.geometry.Bounds
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.testfx.api.FxRobot
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText

/** A real Python code view in a window, extended by the extensions a test gives, for the UI tests of this module. */
internal abstract class EditorUiFixture {
    protected val container = StackPane()
    protected lateinit var stage: Stage
    protected var view: FileView? = null

    /** The project folder of the window the views are in; none by default. */
    protected var projectFolder: Path? = null

    /** The files the views asked the host to open with a position: file, line, column (0-based). */
    protected val openedAt = mutableListOf<Triple<Path, Int, Int>>()

    /** The files the views asked the host to open without a position. */
    protected val openedFiles = mutableListOf<Path>()

    protected fun startStage(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(container, 600.0, 400.0)
        stage.show()
    }

    protected fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    /** A host of a window with [services] and the [extensions] (registered as the code editors' window service). */
    protected fun host(
        extensions: List<CodeEditorExtension>,
        vararg services: Pair<Class<*>, Any>,
    ): FileViewHost {
        val registry =
            WindowServices().apply {
                register(CodeEditorExtensions::class.java, CodeEditorExtensions().apply { extensions.forEach(::add) })
                @Suppress("UNCHECKED_CAST")
                services.forEach { (type, service) -> register(type as Class<Any>, service) }
            }
        return object : FileViewHost {
            override fun openFile(file: Path): Boolean {
                openedFiles.add(file)
                return false
            }

            override fun openFile(
                file: Path,
                line: Int,
                column: Int,
            ): Boolean {
                openedAt += Triple(file, line, column)
                return true
            }

            override fun openWebPage(uri: URI) {}

            override val projectFolder: Path? get() = this@EditorUiFixture.projectFolder

            override fun <T : Any> windowService(type: Class<T>): T? = registry.get(type)
        }
    }

    /**
     * [file] with [text] opened in a Python code view shown in the window and extended by [extensions] after one that
     * hands over the editor; the editor.
     */
    protected fun open(
        robot: FxRobot,
        file: Path,
        text: String,
        extensions: List<CodeEditorExtension>,
        vararg services: Pair<Class<*>, Any>,
    ): ExtensibleCodeEditor {
        file.writeText(text)
        var editor: ExtensibleCodeEditor? = null
        val capture =
            CodeEditorExtension {
                editor = it
                null
            }
        val opened = fx { PythonFileViewer().open(file) }
        view = opened
        robot.interact {
            container.children.setAll(opened.node)
            opened.host = host(listOf(capture) + extensions, *services)
        }
        return checkNotNull(editor) { "the view was not extended" }
    }

    /** The text area of the view. */
    protected fun area(): Node = fx { checkNotNull(view?.node?.lookup(".styled-text-area")) }

    /** Presses [code] (with Shortcut if [shortcut]) on the text area, as a key press reaches it (filters first). */
    protected fun press(
        robot: FxRobot,
        code: KeyCode,
        shortcut: Boolean = false,
    ) {
        val area = area()
        val mac = "mac" in System.getProperty("os.name").lowercase()
        robot.interact {
            Event.fireEvent(
                area,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, shortcut && !mac, false, shortcut && mac),
            )
        }
    }

    /** Presses Ctrl (a literal Ctrl, also on macOS) and [code] on the text area. */
    protected fun pressControl(
        robot: FxRobot,
        code: KeyCode,
    ) {
        val area = area()
        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, true, false, false))
        }
    }

    /** Types [text] into the text area as keys do: each character a key press, then the key typed that inserts it. */
    protected fun typeText(
        robot: FxRobot,
        text: String,
    ) {
        val area = area()
        for (character in text) {
            robot.interact {
                Event.fireEvent(
                    area,
                    KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.UNDEFINED, false, false, false, false),
                )
                Event.fireEvent(
                    area,
                    KeyEvent(
                        KeyEvent.KEY_TYPED,
                        character.toString(),
                        "",
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false,
                    ),
                )
            }
        }
    }

    /** The mouse moves onto the screen point ([screenX], [screenY]) over the text area. */
    protected fun mouseMove(
        robot: FxRobot,
        screenX: Double,
        screenY: Double,
    ) {
        val area = area()
        robot.interact {
            val local = area.screenToLocal(screenX, screenY)
            Event.fireEvent(
                area,
                MouseEvent(
                    MouseEvent.MOUSE_MOVED,
                    local.x,
                    local.y,
                    screenX,
                    screenY,
                    MouseButton.NONE,
                    0,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    null,
                ),
            )
        }
    }

    /** Clicks [node] with [button] as a pointer does: pressed, released, clicked, at its centre. */
    protected fun click(
        robot: FxRobot,
        node: Node,
        button: MouseButton = MouseButton.PRIMARY,
    ) {
        robot.interact {
            val bounds = node.localToScreen(node.boundsInLocal)
            val x = bounds.centerX
            val y = bounds.centerY
            val local = node.screenToLocal(x, y)
            val primary = button == MouseButton.PRIMARY
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                val event =
                    MouseEvent(
                        type,
                        local.x,
                        local.y,
                        x,
                        y,
                        button,
                        1,
                        false,
                        false,
                        false,
                        false,
                        primary,
                        false,
                        !primary,
                        true,
                        false,
                        true,
                        null,
                    )
                Event.fireEvent(node, event)
            }
        }
    }

    /** The popups on screen whose content has [styleClass]. */
    protected fun popups(styleClass: String): List<Popup> =
        fx {
            Window.getWindows().filterIsInstance<Popup>().filter { popup ->
                popup.isShowing && popup.content.any { styleClass in it.styleClass }
            }
        }

    /** The screen bounds of [start, end) in [editor]. */
    protected fun bounds(
        editor: ExtensibleCodeEditor,
        start: Int,
        end: Int = start,
    ): Bounds = fx { checkNotNull(editor.screenBounds(start, end)) }

    protected fun closeView() {
        fx {
            view?.dispose()
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .toList()
                .forEach { it.hide() }
        }
    }
}
