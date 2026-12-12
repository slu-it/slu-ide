package dev.sluide.ide

import dev.sluide.cargo.session.CargoLoad
import dev.sluide.projecttrust.ProjectTrustState
import javafx.event.Event
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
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
    private fun openManifest(robot: FxRobot): Path {
        val manifest = project.resolve("Cargo.toml").apply { writeText("[package]\n") }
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
