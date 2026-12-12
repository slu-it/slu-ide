package dev.sluide.editors.rust.settings

import dev.sluide.editors.rust.RustAnalyzerUpdates
import dev.sluide.editors.rust.RustCheckCommand
import dev.sluide.editors.rust.RustFakes
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.servertools.HttpAnswer
import dev.sluide.servertools.ServerToolDialogs
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.TextField
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Rust page is the shared server-tool page configured for rust-analyzer (its place, heading, note and the language
 * in its delete question) plus the cargo path and the check command, whose rules are in [RustSettingsPageModelTest].
 * The shared page's behaviour is tested in server-tools (`ServerToolSettingsPageUiTest`). Needs a display, see the
 * `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class RustSettingsPageUiTest {
    @TempDir
    lateinit var dir: Path

    private val fakes by lazy { RustFakes(dir) }
    private val cargo by lazy { CargoSettings(fakes.store) }
    private val questions = mutableListOf<String>()
    private val offered = mutableListOf<String>()
    private var picked: Path? = null
    private val root = StackPane()

    private val page by lazy {
        // Installed before the page is made: Delete needs a version to delete.
        val installer = fakes.installer()
        installer.install(null)
        fakes.runQueued()
        val updates = RustAnalyzerUpdates(fakes.tool, { HttpAnswer(404, emptyMap(), "") }, Runnable::run, { it.run() })
        val dialogs =
            object : ServerToolDialogs {
                override fun confirmDelete(question: String): Boolean {
                    questions += question
                    return false
                }

                override fun chooseExecutable(current: String): Path? = null
            }
        RustSettingsPage(fakes.settings, cargo, installer, updates, dialogs) {
            offered += it
            picked
        }
    }

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 700.0, 600.0)
        stage.show()
    }

    private fun button(
        robot: FxRobot,
        text: String,
    ) = robot.lookup(".button").queryAllAs(Button::class.java).single { it.text == text }

    private fun labels(robot: FxRobot) = robot.lookup(".label").queryAllAs(Label::class.java).map { it.text }

    private fun field(robot: FxRobot) = robot.lookup("#rust-cargo-path").queryAs(TextField::class.java)

    @Suppress("UNCHECKED_CAST")
    private fun choice(robot: FxRobot) =
        robot.lookup("#rust-check-command").queryAs(ComboBox::class.java) as ComboBox<RustCheckCommand>

    private fun show(robot: FxRobot) =
        robot.interact {
            root.children += page.node
            page.load()
        }

    @Test
    fun `Languages, Rust shows rust-analyzer, its note and the extras, and Delete asks about Rust's code intelligence`(
        robot: FxRobot,
    ) {
        assertEquals(listOf("Languages", "Rust"), page.path)
        show(robot)

        val labels = labels(robot)
        assertTrue("rust-analyzer, the language server for Rust" in labels, labels.toString())
        assertTrue(
            labels.any { it.contains("needs a Rust toolchain (cargo, rustc and the rust-src component") },
            "$labels",
        )
        assertTrue("Cargo" in labels && "Check on save" in labels, labels.toString())
        assertTrue(RustSettingsPageModel.CARGO_HINT in labels, labels.toString())
        assertTrue(RustSettingsPageModel.CHECK_HINT in labels, labels.toString())

        robot.interact { button(robot, "Delete…").fire() }
        assertEquals(
            listOf(
                "Delete rust-analyzer 2026-12-07? The files in ${fakes.root} are removed permanently; Rust code " +
                    "intelligence then needs rust-analyzer to be installed again.",
            ),
            questions,
        )
    }

    @Test
    fun `the field and the choice show the stored values, and Apply stores what they hold`(robot: FxRobot) {
        cargo.apply("/opt/cargo/bin/cargo")
        fakes.settings.applyCheckCommand(RustCheckCommand.CLIPPY)
        show(robot)
        assertEquals("/opt/cargo/bin/cargo", field(robot).text)
        assertEquals(RustCheckCommand.CLIPPY, choice(robot).value)
        // What the control shows: the closed box for the stored value, the converter for every choice.
        assertEquals(
            listOf("cargo clippy"),
            robot.lookup("#rust-check-command .list-cell").queryAllAs(ListCell::class.java).mapNotNull { it.text },
        )
        assertEquals(
            listOf("cargo check", "cargo clippy", "Off"),
            choice(robot).items.map { choice(robot).converter.toString(it) },
        )

        robot.interact {
            field(robot).text = "/usr/bin/cargo"
            choice(robot).value = RustCheckCommand.OFF
        }
        assertEquals("/opt/cargo/bin/cargo", cargo.path)
        assertEquals(RustCheckCommand.CLIPPY, fakes.settings.checkCommand)
        robot.interact { page.apply() }

        assertEquals("/usr/bin/cargo", cargo.path)
        assertEquals(RustCheckCommand.OFF, fakes.settings.checkCommand)
        robot.interact {
            field(robot).text = ""
            page.apply()
        }
        assertNull(cargo.path)
    }

    @Test
    fun `the page's node shows the stored values and hint before any load, and a later load shows changed ones`(
        robot: FxRobot,
    ) {
        cargo.apply("relative/cargo")
        fakes.settings.applyCheckCommand(RustCheckCommand.OFF)

        robot.interact { root.children += page.node }

        assertEquals("relative/cargo", field(robot).text)
        assertEquals(RustCheckCommand.OFF, choice(robot).value)
        assertTrue(
            "Not an absolute path; Thoreau ignores it and looks for cargo itself." in labels(robot),
            labels(robot).toString(),
        )
        cargo.apply("/other/cargo")
        fakes.settings.applyCheckCommand(RustCheckCommand.CLIPPY)

        robot.interact { page.load() }

        assertEquals("/other/cargo", field(robot).text)
        assertEquals(RustCheckCommand.CLIPPY, choice(robot).value)
    }

    @Test
    fun `the extras look like the page's other parts`(robot: FxRobot) {
        show(robot)

        val headings = robot.lookup(".label-heading").queryAllAs(Label::class.java).map { it.text }
        assertTrue("Cargo" in headings && "Check on save" in headings, headings.toString())
        for (text in listOf(RustSettingsPageModel.CARGO_HINT, RustSettingsPageModel.CHECK_HINT)) {
            val hint = robot.lookup(".preview-caption").queryAllAs(Label::class.java).single { it.text == text }
            assertTrue(hint.isWrapText, text)
        }
        assertEquals("Found automatically", field(robot).promptText)
        assertEquals(Priority.ALWAYS, HBox.getHgrow(field(robot)))
        assertEquals("", choice(robot).converter.toString(null))
    }

    @Test
    fun `the page of the Spring constructor builds and loads with the real file chooser unused`(robot: FxRobot) {
        val installer = fakes.installer()
        val updates = RustAnalyzerUpdates(fakes.tool, { HttpAnswer(404, emptyMap(), "") }, Runnable::run, { it.run() })
        cargo.apply("/opt/cargo/bin/cargo")
        val spring = RustSettingsPage(fakes.settings, cargo, installer, updates)

        robot.interact {
            root.children += spring.node
            spring.load()
        }

        assertEquals("/opt/cargo/bin/cargo", field(robot).text)
    }

    @Test
    fun `the hint under the field follows the typed cargo path`(robot: FxRobot) {
        show(robot)

        robot.interact { field(robot).text = "relative/cargo" }
        assertTrue(
            "Not an absolute path; Thoreau ignores it and looks for cargo itself." in labels(robot),
            labels(robot).toString(),
        )

        robot.interact { field(robot).text = "" }
        assertTrue(RustSettingsPageModel.CARGO_HINT in labels(robot), labels(robot).toString())
    }

    @Test
    fun `Browse offers the typed path to the chooser and fills the field with the pick`(robot: FxRobot) {
        show(robot)
        robot.interact { field(robot).text = "/old/cargo" }
        picked = Path.of("/picked/cargo")

        robot.interact { robot.lookup("#rust-cargo-browse").queryAs(Button::class.java).fire() }

        assertEquals("/picked/cargo", field(robot).text)
        assertEquals(listOf("/old/cargo"), offered)
    }
}
