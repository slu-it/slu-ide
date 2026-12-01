package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.SourceChoice
import dev.sluide.editors.intelligence.showSourceChooser
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.StackPane
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [showSourceChooser] in a window: the preselected row, the filter's first row selected, the index it hands on, and
 * the placeholder when nothing matches. Needs a scene for the popup's focus and key routing.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class SourceChooserUiTest {
    private lateinit var button: Button
    private val chosen = mutableListOf<Int>()
    private val choices = listOf("alpha", "beta", "delta", "dock").map { SourceChoice(it, "detail") }

    @Start
    fun start(stage: Stage) {
        button = Button("editor")
        stage.scene = Scene(StackPane(button), 600.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx { popup()?.hide() }
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    private fun popup(): Popup? =
        Window.getWindows().filterIsInstance<Popup>().singleOrNull { popup ->
            popup.isShowing && popup.content.any { "search-popup" in it.styleClass }
        }

    private fun list(): ListView<*> =
        fx {
            checkNotNull(popup()).content.single().lookup(".caret-popup-list") as ListView<*>
        }

    private fun open(
        robot: FxRobot,
        selected: Int?,
    ) {
        val editor =
            FakeCodeEditor(
                java.nio.file.Path
                    .of("a.json"),
                "",
            ).apply { popupOwner = button }
        robot.interact {
            button.requestFocus()
            showSourceChooser(editor, choices, selected, "No schemas here") { chosen += it }
        }
        assertTrue(fx { popup() != null }, "the chooser shows")
    }

    private fun type(
        robot: FxRobot,
        text: String,
    ) = robot.interact {
        (checkNotNull(popup()).content.single().lookup(".search-popup-field") as TextField).text = text
    }

    private fun labels(): List<String> =
        fx {
            checkNotNull(popup())
                .content
                .single()
                .lookupAll(".caret-popup-label")
                .map { (it as Label).text }
        }

    @Test
    fun `the preselected choice is the selected row`(robot: FxRobot) {
        open(robot, selected = 2)

        assertEquals(listOf("alpha", "beta", "delta", "dock"), labels())
        assertEquals(
            List(4) { "detail" },
            fx {
                checkNotNull(
                    popup(),
                ).content.single().lookupAll(".caret-popup-secondary").map { (it as Label).text }
            },
            "each row shows its detail at the right",
        )
        assertEquals(2, fx { list().selectionModel.selectedItem })
    }

    @Test
    fun `typing keeps the matching rows with the first selected and Enter hands on its index in the choices`(
        robot: FxRobot,
    ) {
        open(robot, selected = 3)
        assertEquals(3, fx { list().selectionModel.selectedItem })

        type(robot, "d")

        assertEquals(listOf("delta", "dock"), labels())
        assertEquals(2, fx { list().selectionModel.selectedItem }, "the first match, not the preselected one")
        robot.interact {
            val field = checkNotNull(popup()).content.single().lookup(".search-popup-field")
            Event.fireEvent(field, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }
        assertEquals(listOf(2), chosen)
    }

    @Test
    fun `a query that matches nothing shows the placeholder`(robot: FxRobot) {
        open(robot, selected = null)

        type(robot, "xyz")

        assertEquals(emptyList(), labels())
        val placeholder =
            fx { (checkNotNull(popup()).content.single().lookup(".caret-popup-placeholder") as Label).text }
        assertEquals("No schemas here", placeholder)
    }
}
