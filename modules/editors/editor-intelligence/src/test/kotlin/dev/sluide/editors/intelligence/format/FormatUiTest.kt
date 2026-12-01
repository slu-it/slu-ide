package dev.sluide.editors.intelligence.format

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.keypath.KeyPathFeature
import dev.sluide.languageservers.FakeLanguageServers
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.event.Event
import javafx.event.EventHandler
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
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
 * The format actions in a real code view with a fake format source, on the real threads: the context menu's items, a
 * result applied as one undo step, Shortcut+Alt+L, the note at the caret and the items of a read-only editor. What
 * each decides is `FormatEditorTest`'s. Needs a display: the menu, the key routing, the undo manager and the note's
 * popup exist only in a shown code view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FormatUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private lateinit var sourceHandle: AutoCloseable

    /** The actions the source was asked to run. */
    private val asked = CopyOnWriteArrayList<FormatAction>()

    /** What the source answers, given the request; puts a space after each colon by default. */
    @Volatile
    private var answer: (FormatRequest) -> FormatResult? = {
        FormatResult.Changed(0, it.text.length, it.text.replace(":", ": "), 0)
    }

    private val source =
        object : FormatSource {
            override val actions = listOf(FormatAction.REFORMAT, FormatAction.MINIFY)

            override fun format(
                file: Path,
                action: FormatAction,
                request: FormatRequest,
                cancelled: () -> Boolean,
            ): FormatResult? {
                asked += action
                return answer(request)
            }
        }

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        closeView()
        fx { intelligence.close() }
        servers.close()
    }

    private fun openFormats(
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
                    KeyPathFeature(),
                    FormatFeature(),
                ) { emptyList() }
            }
        sourceHandle = fx { intelligence.addFormatSource({ it.toString().endsWith(".json") }, source) }
        val editor = open(robot, dir.resolve("a.json"), text, listOf(intelligence))
        robot.interact { area().requestFocus() }
        return editor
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
    fun `the context menu runs the source's actions, and its change is one undo step`(robot: FxRobot) {
        val editor = openFormats(robot, "{\"a\":1,\n\"b\":2}\n")
        val menu = contextMenu(robot)
        val texts = fx { menu.items.map { it.text } }
        assertTrue(texts.containsAll(listOf("Reformat File", "Minify File")), texts.toString())

        robot.interact {
            menu.items.single { it.text == "Reformat File" }.fire()
            menu.hide()
        }

        awaitTrue("the change") { fx { editor.text } == "{\"a\": 1,\n\"b\": 2}\n" }
        assertEquals(listOf(FormatAction.REFORMAT), asked.toList())
        assertTrue(fx { editor.dirty.get() }, "a user edit")
        press(robot, KeyCode.Z, shortcut = true)
        assertEquals("{\"a\":1,\n\"b\":2}\n", fx { editor.text }, "one undo restores all of it")
    }

    @Test
    fun `Shortcut+Alt+L on the focused editor runs Reformat and takes the key`(robot: FxRobot) {
        val editor = openFormats(robot, "{\"a\":1}\n")
        val mac = "mac" in System.getProperty("os.name").lowercase()
        var reached = false
        val handler = EventHandler<KeyEvent> { reached = true }

        robot.interact {
            container.addEventHandler(KeyEvent.KEY_PRESSED, handler)
            Event.fireEvent(area(), KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.L, false, !mac, true, mac))
            container.removeEventHandler(KeyEvent.KEY_PRESSED, handler)
        }

        awaitTrue("the change") { fx { editor.text } == "{\"a\": 1}\n" }
        assertEquals(listOf(FormatAction.REFORMAT), asked.toList())
        assertFalse(reached, "the binding consumed the press")
        assertTrue(fx { area().scene.focusOwner === area() }, "the focus stays in the editor")
    }

    @Test
    fun `the Code menu acts only while the editor has the focus, notes no change needed, detaching hides it`(
        robot: FxRobot,
    ) {
        answer = { FormatResult.Unchanged }
        openFormats(robot, "{\"a\": 1}\n")
        val elsewhere = TextField()
        robot.interact {
            container.children.add(elsewhere)
            elsewhere.requestFocus()
        }
        assertFalse(fx { intelligence.format(FormatAction.MINIFY) }, "the focus is outside the editor")
        assertEquals(emptyList(), asked.toList())

        robot.interact {
            container.children.remove(elsewhere)
            area().requestFocus()
        }
        assertTrue(fx { intelligence.format(FormatAction.MINIFY) })

        awaitTrue("the note") { noteTexts() == listOf("Already minified") }
        robot.interact { sourceHandle.close() }
        assertEquals(emptyList(), noteTexts())
    }
}
