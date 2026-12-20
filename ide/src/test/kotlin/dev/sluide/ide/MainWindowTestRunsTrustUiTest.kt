package dev.sluide.ide

import dev.sluide.projecttrust.ProjectTrustCheck
import dev.sluide.projecttrust.ProjectTrustState
import dev.sluide.rustcommon.CargoTrustCheck
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** UI tests of the Tests tab's notice while the folder's Cargo trust is refused (ADR 0217). Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowTestRunsTrustUiTest : MainWindowUiFixture() {
    override val extraTrustChecks: List<ProjectTrustCheck> get() = listOf(CargoTrustCheck())

    @Start
    fun start(stage: Stage) = startView(stage)

    @Test
    fun `Run Tests in a folder whose Cargo trust was refused says so, and Review asks for the trust again`(
        robot: FxRobot,
    ) {
        project.resolve("Cargo.toml").writeText("[package]\nname = \"demo\"\n")
        val lib =
            project.resolve("src/lib.rs").apply {
                parent.createDirectories()
                writeText("")
            }
        val asked = mutableListOf<ProjectTrustState>()
        mainWindow.trust.confirmTrust = { _, state ->
            asked += state
            false
        }
        robot.interact {
            projectService.open(project)
            editorArea.open(lib)
        }
        eventually(robot) { assertEquals(1, asked.size) }
        eventually(robot) { assertTrue(projectTrust.state.get() is ProjectTrustState.Untrusted) }

        robot.interact { fileExplorer.fileActions.single { it.label == "Run Tests" }.perform(lib) }

        eventually(robot) {
            val texts = robot.lookup(".label").queryAllAs(Label::class.java).map { it.text.orEmpty() }
            assertTrue("Cargo is off until the folder is trusted." in texts, texts.toString())
        }
        robot.interact {
            robot
                .lookup(".tests-notice-actions .button")
                .queryAllAs(Button::class.java)
                .single { it.text == "Review…" }
                .fire()
        }

        assertEquals(2, asked.size, "Review… asks about the trust again")
        assertTrue(asked.last() is ProjectTrustState.Untrusted)
    }
}
