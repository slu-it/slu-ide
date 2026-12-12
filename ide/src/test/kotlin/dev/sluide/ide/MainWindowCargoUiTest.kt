package dev.sluide.ide

import dev.sluide.cargo.session.CargoLoad
import dev.sluide.cargo.versions.IndexResponse
import dev.sluide.projecttrust.ProjectTrustState
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.io.ByteArrayInputStream
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** UI tests of the main window with the Cargo view of a `Cargo.toml` open. Needs a display, see the `uiTest` task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowCargoUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /**
     * Writes the project's `Cargo.toml` and a fake cargo, chosen in the settings, whose `cargo metadata` lists a
     * workspace without members; opens the project and the manifest in its Cargo view.
     */
    private fun openManifest(
        robot: FxRobot,
        text: String = "[package]\n",
    ): Path {
        val manifest = project.resolve("Cargo.toml").apply { writeText(text) }
        val cargo =
            home.resolve("bin/cargo").apply {
                parent.createDirectories()
                val json = """{"version":1,"workspace_root":"$project","workspace_members":[],"packages":[]}"""
                writeText("#!/bin/sh\ncat <<'EOF'\n$json\nEOF\n")
                toFile().setExecutable(true)
            }
        cargoSettings.apply(cargo.toString())
        robot.interact {
            projectService.open(project)
            editorArea.open(manifest)
        }
        return manifest
    }

    private fun marks(robot: FxRobot) = robot.lookup(".diagnostic-information").queryAll<Node>()

    private fun popupItems(): List<String> =
        WaitForAsyncUtils
            .asyncFx<List<String>> {
                Window
                    .getWindows()
                    .filterIsInstance<Popup>()
                    .filter { it.isShowing }
                    .flatMap { popup -> popup.content.filter { "caret-popup" in it.styleClass } }
                    .flatMap { root -> (root.lookup(".caret-popup-list") as ListView<*>).items.map { it.toString() } }
            }.get()

    @Test
    fun `Check Crate Versions marks an outdated dependency, Alt+Enter updates it and the mark goes`(robot: FxRobot) {
        // The newest lines of the recorded itoa answer (index.crates.io/it/oa/itoa) around the one the manifest asks for.
        val index = "{\"vers\":\"0.4.8\",\"yanked\":false}\n{\"vers\":\"1.0.19\",\"yanked\":false}\n"
        crateIndexAnswer = { IndexResponse(200, ByteArrayInputStream(index.toByteArray())) }
        val manifest = "[dependencies]\nitoa = \"0.4\"\n"
        openManifest(robot, manifest)
        val area = shownArea(robot)
        WaitForAsyncUtils.waitForFxEvents()
        assertTrue(marks(robot).isEmpty(), "no mark before the check")

        robot.interact {
            robot
                .lookup(".button")
                .queryAllAs(Button::class.java)
                .single { it.text == "Check Crate Versions" }
                .fire()
        }

        // The mark comes only through the refresh after the check: nothing is edited.
        eventually(robot) { assertTrue(marks(robot).isNotEmpty(), "the information mark") }
        assertEquals(1, crateIndexRequests.size)
        robot.interact {
            area.requestFocus()
            area.moveTo(manifest.indexOf("0.4"))
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, true, false))
        }
        eventually(robot) { assertTrue(popupItems().any { "Update to 1.0.19" in it }, popupItems().toString()) }
        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        eventually(robot) { assertEquals("[dependencies]\nitoa = \"1.0\"\n", area.text) }
        eventually(robot) { assertTrue(marks(robot).isEmpty(), "the mark is gone after the re-analysis") }
    }

    @Test
    fun `a saved Cargo toml marks the loaded workspace of its root stale`(robot: FxRobot) {
        openManifest(robot)
        val session = cargoViews.single().session
        // A load while the trust is checked would be refused.
        eventually(robot) { assertIs<ProjectTrustState.Trusted>(projectTrust.state.get()) }
        session.load(project)
        eventually(robot) { assertIs<CargoLoad.Loaded>(session.state(project)) }

        robot.interact {
            shownArea(robot).appendText("name = \"a\"\n")
            pressShortcutS(shownArea(robot))
        }

        eventually(robot) { assertTrue(assertIs<CargoLoad.Loaded>(session.state(project)).stale) }
    }

    @Test
    fun `the arguments field of a Cargo view keeps Space and Escape, which the window does not take`(robot: FxRobot) {
        openManifest(robot)
        val field = robot.lookup(".run-arguments").queryAs(TextField::class.java)
        robot.interact {
            field.requestFocus()
            field.text = "--release"
            field.positionCaret(field.length)
        }

        robot.interact {
            Event.fireEvent(field, KeyEvent(KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false))
            Event.fireEvent(
                field,
                KeyEvent(KeyEvent.KEY_TYPED, " ", " ", KeyCode.UNDEFINED, false, false, false, false),
            )
            Event.fireEvent(field, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false))
        }

        robot.interact {
            assertEquals("--release ", field.text)
            assertSame(field, field.scene.focusOwner)
        }
    }
}
