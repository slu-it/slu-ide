package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.ui.CaretOverlays
import dev.sluide.languageservers.FakeLanguageServers
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.event.Event
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.stage.Popup
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The copy actions and the Go to field of the key paths in a real code view with a fake key path source: the context
 * menu's Copy submenu and a click copying, the copy key, the status item's menu, and the Go to field (its place, focus,
 * jump, message and Escape). What each decides is `KeyPathActionsTest`'s and `KeyPathGoToTest`'s. Needs a display: the
 * menu and the popups, the key routing and the focus exist only in a shown code view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class KeyPathActionsUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private lateinit var sourceHandle: AutoCloseable

    /** What the copies put on the clipboard (the real one is the host's). */
    private val clipboard = CopyOnWriteArrayList<String>()

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        closeView()
        fx { intelligence.close() }
        servers.close()
    }

    /**
     * An index whose nodes are the text's lines: the copies `jq / yq   .<line text>` and `Pointer   /<line text>`; a
     * blank line has no node. `find` leads to the start of the line reading the query, else nowhere.
     */
    private class LineLookup(
        private val text: String,
    ) : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace? {
            val start = text.lastIndexOf('\n', offset - 1) + 1
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val line = text.substring(start, end)
            if (line.isBlank()) return null
            return KeyPathPlace(
                null,
                emptyList(),
                listOf(KeyPathCopy("jq / yq", ".$line"), KeyPathCopy("Pointer", "/$line")),
                null,
            )
        }

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget {
            val at = text.lines().indexOf(query)
            return if (at < 0) {
                KeyPathTarget.NotFound("Not found: $query")
            } else {
                KeyPathTarget.Found(text.lines().take(at).sumOf { it.length + 1 })
            }
        }
    }

    private fun openKeyPaths(
        robot: FxRobot,
        text: String,
    ): ExtensibleCodeEditor {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    SourceDiagnosticsFeature(),
                    KeyPathFeature(clipboard = { clipboard += it }),
                ) { emptyList() }
            }
        sourceHandle =
            fx {
                intelligence.addKeyPathSource({ it.toString().endsWith(".json") }, "JSON") { _, indexed, _ ->
                    LineLookup(indexed)
                }
            }
        val editor = open(robot, dir.resolve("a.json"), text, listOf(intelligence))
        robot.interact { area().requestFocus() }
        awaitTrue("indexed") { fx { KeyPathEditors.of(editor)?.runner?.fresh == true } }
        return editor
    }

    /**
     * Presses Shortcut+Alt+Shift+[code] on the text area, as a key press reaches it; whether it went on to the area's
     * parents, which a press an editor binding took does not (a fired event is copied on its way).
     */
    private fun pressChord(
        robot: FxRobot,
        code: KeyCode,
    ): Boolean {
        val area = area()
        val mac = "mac" in System.getProperty("os.name").lowercase()
        var reached = false
        val handler = javafx.event.EventHandler<KeyEvent> { reached = true }
        robot.interact {
            container.addEventHandler(KeyEvent.KEY_PRESSED, handler)
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, true, !mac, true, mac))
            container.removeEventHandler(KeyEvent.KEY_PRESSED, handler)
        }
        return reached
    }

    /** The menu RichTextFX shows for the text area (its `contextMenu` property; the module has no compile access). */
    private fun areaMenu(): ContextMenu = area().javaClass.getMethod("getContextMenu").invoke(area()) as ContextMenu

    /** The context menu of the text area shown at its top left, which asks the providers for their items. */
    private fun contextMenu(robot: FxRobot): ContextMenu {
        val menu = fx { areaMenu() }
        robot.interact {
            val bounds = area().localToScreen(area().boundsInLocal)
            menu.show(area(), bounds.minX + 5, bounds.minY + 5)
        }
        return menu
    }

    /** The texts of the note shown at the caret. */
    private fun noteTexts(): List<String> =
        fx {
            popups("caret-popup").flatMap { popup ->
                popup.content.flatMap { it.lookupAll(".label").map { label -> (label as Label).text } }
            }
        }

    @Test
    fun `the context menu has the Copy JSON Path submenu with the notations, and a click copies and notes it`(
        robot: FxRobot,
    ) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(8) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }

        val menu = contextMenu(robot)

        val copy = fx { menu.items.filterIsInstance<Menu>().single { it.text == "Copy JSON Path" } }
        assertEquals(listOf("jq / yq   .beta", "Pointer   /beta"), fx { copy.items.map { it.text } })
        assertTrue(fx { menu.items.any { it.text == "Go to JSON Path…" } })
        robot.interact { copy.items[1].fire() }
        assertEquals(listOf("/beta"), clipboard.toList())
        awaitTrue("the note") { noteTexts() == listOf("Copied /beta") }
        robot.interact { menu.hide() }
    }

    @Test
    fun `Shortcut+Alt+Shift+C copies the first notation and notes it`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }

        pressChord(robot, KeyCode.C)

        assertEquals(listOf(".alpha"), clipboard.toList())
        awaitTrue("the note") { noteTexts() == listOf("Copied .alpha") }
    }

    @Test
    fun `a right-click on the status item opens the copy items at the point, and a click copies`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }
        val before =
            fx {
                javafx.stage.Window
                    .getWindows()
                    .toList()
            }

        robot.interact { KeyPathEditors.of(editor)?.statusMenu(stage.x + 40, stage.y + 60) }

        val menu =
            fx {
                javafx.stage.Window
                    .getWindows()
                    .filterIsInstance<javafx.stage.PopupWindow>()
                    .filter { it !in before && it.isShowing }
                    .filterIsInstance<ContextMenu>()
                    .single()
            }
        assertEquals(listOf("jq / yq   .alpha", "Pointer   /alpha"), fx { menu.items.map { it.text } })
        robot.interact { menu.items[0].fire() }
        assertEquals(listOf(".alpha"), clipboard.toList())
    }

    @Test
    fun `detaching the key path source hides an open status menu, which would copy the old path`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }
        val before =
            fx {
                javafx.stage.Window
                    .getWindows()
                    .toList()
            }
        robot.interact { KeyPathEditors.of(editor)?.statusMenu(stage.x + 40, stage.y + 60) }
        val menu =
            fx {
                javafx.stage.Window
                    .getWindows()
                    .filterIsInstance<ContextMenu>()
                    .single { it !in before && it.isShowing }
            }

        robot.interact { sourceHandle.close() }

        assertFalse(fx { menu.isShowing })
    }

    @Test
    fun `a second status menu replaces the first, so only one is open`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }
        val before =
            fx {
                javafx.stage.Window
                    .getWindows()
                    .toList()
            }

        fun shown() =
            fx {
                javafx.stage.Window
                    .getWindows()
                    .filterIsInstance<ContextMenu>()
                    .filter { it !in before && it.isShowing }
            }

        robot.interact { KeyPathEditors.of(editor)?.statusMenu(stage.x + 40, stage.y + 60) }
        val first = shown().single()
        robot.interact { KeyPathEditors.of(editor)?.statusMenu(stage.x + 60, stage.y + 80) }

        assertFalse(fx { first.isShowing })
        assertEquals(1, shown().size)
    }

    /** The Go to field's popup, once it shows. */
    private fun goToPopup(): Popup {
        awaitTrue("the Go to field") { popups("go-to-key-path-popup").isNotEmpty() }
        return popups("go-to-key-path-popup").first()
    }

    private fun goToField(): TextField =
        fx { goToPopup().content.single().lookup(".go-to-key-path-field") as TextField }

    private fun goToProblem(): Label = fx { goToPopup().content.single().lookup(".go-to-key-path-problem") as Label }

    private fun press(
        robot: FxRobot,
        field: TextField,
        code: KeyCode,
    ) {
        robot.interact {
            Event.fireEvent(
                field,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false),
            )
        }
    }

    private fun enter(
        robot: FxRobot,
        field: TextField,
        query: String,
    ) {
        robot.interact { field.text = query }
        press(robot, field, KeyCode.ENTER)
    }

    private fun areaFocused() = fx { area().scene.focusOwner === area() }

    @Test
    fun `Shortcut+Alt+Shift+G opens the Go to field at the top centre of the text with the focus in it`(
        robot: FxRobot,
    ) {
        openKeyPaths(robot, "alpha\nbeta\n")

        pressChord(robot, KeyCode.G)

        val popup = goToPopup()
        val field = goToField()
        assertTrue(fx { field.scene.focusOwner === field }, "the focus is in the field")
        assertEquals(".spec.containers[0].image, \$.a, /a/0, a.b", fx { field.promptText })
        assertEquals("Go to JSON Path", fx { (popup.content.single().lookup(".go-to-key-path-title") as Label).text })
        val area = fx { area().localToScreen(area().boundsInLocal) }
        assertEquals(area.minX + (area.width - fx { popup.width }) / 2, fx { popup.x }, 3.0, "centred")
        assertEquals(area.minY + 8, fx { popup.y }, 1.0, "at the top")
    }

    @Test
    fun `a query that leads nowhere keeps the field open with the message under it`(robot: FxRobot) {
        openKeyPaths(robot, "alpha\nbeta\n")
        pressChord(robot, KeyCode.G)

        enter(robot, goToField(), "zeta")

        assertEquals("Not found: zeta", fx { goToProblem().text })
        assertTrue(fx { goToProblem().isVisible })
        assertTrue(fx { goToPopup().isShowing })
    }

    @Test
    fun `Enter on a found query moves the caret, closes the field and gives the text the focus back`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        pressChord(robot, KeyCode.G)

        enter(robot, goToField(), "beta")

        awaitTrue("the field closed") { popups("go-to-key-path-popup").isEmpty() }
        assertEquals(6, fx { editor.caretOffset })
        awaitTrue("the focus is back in the text") { areaFocused() }
        assertTrue(fx { intelligence.back() }, "recorded for Back")
    }

    @Test
    fun `Escape closes the field without moving and gives the text the focus back`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        pressChord(robot, KeyCode.G)

        press(robot, goToField(), KeyCode.ESCAPE)

        awaitTrue("the field closed") { popups("go-to-key-path-popup").isEmpty() }
        awaitTrue("the focus is back in the text") { areaFocused() }
        assertEquals(0, fx { editor.caretOffset })
    }

    @Test
    fun `the Navigate hook and the context menu item open the field of the focused editor`(robot: FxRobot) {
        openKeyPaths(robot, "alpha\nbeta\n")
        assertEquals(null, fx { intelligence.goToKeyPathBlocker() })

        assertTrue(fx { intelligence.goToKeyPath() })
        press(robot, goToField(), KeyCode.ESCAPE)
        awaitTrue("the field closed") { popups("go-to-key-path-popup").isEmpty() }
        awaitTrue("the focus is back in the text") { areaFocused() }

        val menu = contextMenu(robot)
        robot.interact { menu.items.single { it.text == "Go to JSON Path…" }.fire() }
        goToPopup()
    }

    @Test
    fun `the field is a caret overlay, replacing the copy note and replaced by another overlay`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }
        pressChord(robot, KeyCode.C)
        awaitTrue("the note") { popups("caret-popup").isNotEmpty() }

        pressChord(robot, KeyCode.G)

        goToPopup()
        awaitTrue("the note is gone") { popups("caret-popup").isEmpty() }
        // Another overlay of the editor, as a hover or a quick-fix list is: it sees the field, and showing hides it.
        val other = fx { CaretOverlays.register(editor, { false }) {} }
        assertTrue(fx { other.othersShowing() }, "the field is an overlay of the editor")
        robot.interact { other.shown() }
        awaitTrue("the field is gone") { popups("go-to-key-path-popup").isEmpty() }
        assertFalse(fx { other.othersShowing() })
        robot.interact { other.close() }
    }

    @Test
    fun `both chords are taken by the editor, so nothing beyond its text area sees them`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }

        assertFalse(pressChord(robot, KeyCode.C), "copy")
        assertFalse(pressChord(robot, KeyCode.G), "go to")
    }

    @Test
    fun `detaching the key path source takes an open field away`(robot: FxRobot) {
        openKeyPaths(robot, "alpha\nbeta\n")
        pressChord(robot, KeyCode.G)
        goToPopup()

        robot.interact { sourceHandle.close() }

        awaitTrue("the field closed") { popups("go-to-key-path-popup").isEmpty() }
    }

    @Test
    fun `Go to Path acts only while the text has the focus, and says no when the editor left the window`(
        robot: FxRobot,
    ) {
        openKeyPaths(robot, "alpha\nbeta\n")
        assertEquals(null, fx { intelligence.goToKeyPathBlocker() })
        val elsewhere = TextField()
        robot.interact {
            container.children += elsewhere
            elsewhere.requestFocus()
        }
        assertEquals("no editor with key paths focused", fx { intelligence.goToKeyPathBlocker() })
        assertFalse(fx { intelligence.goToKeyPath() })
        assertEquals(emptyList(), popups("go-to-key-path-popup"))

        robot.interact { area().requestFocus() }
        assertEquals(null, fx { intelligence.goToKeyPathBlocker() })

        robot.interact {
            intelligence.keyPathNavigations.isFocused = { true }
            container.children.remove(view?.node)
        }
        assertFalse(fx { intelligence.goToKeyPath() }, "the field has no window to show in")
    }

    /** A key [type] event of [character] with [code] fired at [target], as Linux delivers a chord's characters. */
    private fun fire(
        robot: FxRobot,
        target: javafx.scene.Node,
        type: javafx.event.EventType<KeyEvent>,
        code: KeyCode,
        character: String = "",
    ) {
        robot.interact { Event.fireEvent(target, KeyEvent(type, character, "", code, false, false, false, false)) }
    }

    @Test
    fun `the character the opening chord types is not put into the field, a typed one after its release is`(
        robot: FxRobot,
    ) {
        openKeyPaths(robot, "alpha\nbeta\n")
        pressChord(robot, KeyCode.G)
        val field = goToField()

        // Linux delivers the chord's character after the focus moved into the field, while the keys are held.
        fire(robot, field, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "G")
        fire(robot, field, KeyEvent.KEY_RELEASED, KeyCode.G)
        assertEquals("", fx { field.text }, "the chord's character is dropped")

        fire(robot, field, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "a")
        assertEquals("a", fx { field.text }, "what is typed after the release goes in")
    }

    @Test
    fun `the next key press ends the dropping of the chord's character even without a release`(robot: FxRobot) {
        openKeyPaths(robot, "alpha\nbeta\n")
        pressChord(robot, KeyCode.G)
        val field = goToField()

        fire(robot, field, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "G")
        assertEquals("", fx { field.text }, "the chord's character is dropped")

        fire(robot, field, KeyEvent.KEY_PRESSED, KeyCode.A)
        fire(robot, field, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "a")
        assertEquals("a", fx { field.text }, "a key pressed after the chord is typed")
    }

    @Test
    fun `the character the copy chord types changes nothing in the text`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(1) }
        awaitTrue("the place at the caret") { fx { KeyPathEditors.of(editor)?.shown?.place != null } }

        pressChord(robot, KeyCode.C)
        // The key binding of COPY_KEY_PATH_KEYS (editor.addKeyBinding in KeyPathFeature) consumes the typed key that
        // follows a handled press, so the text area never sees the "C".
        fire(robot, area(), KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "C")
        fire(robot, area(), KeyEvent.KEY_RELEASED, KeyCode.C)

        assertEquals("alpha\nbeta\n", fx { editor.text })
    }
}
