package dev.sluide.testruns.ui

import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.settings.FontSettings
import dev.sluide.settings.SettingsStore
import dev.sluide.testruns.TestRunStatus
import javafx.application.Platform
import javafx.scene.Scene
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

// UI tests: the Tests tab in a real editor area, which asks before closing it and disposes it.
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class TestsTabUiTest : TestsViewUiFixture() {
    @TempDir
    lateinit var settingsDir: Path

    private val watcher = FileWatcher(Platform::runLater, 50.milliseconds)
    private lateinit var area: EditorArea

    /** The warnings the area asked to close tabs with, and the answer it gets. */
    private val asked = mutableListOf<List<String>>()
    private var answer = false

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        createRuns()
        val fallback = DefaultTextFileViewer()
        val fonts =
            FontSettings(SettingsStore(settingsDir.resolve("settings.properties")), FontSettings.systemDefaults())
        area =
            EditorArea(FileViewers(listOf(fallback), fallback), watcher, fonts).apply {
                confirmClose = { warnings ->
                    asked += warnings
                    answer
                }
            }
        tab = runs.createTab() as TestsTab
        area.openOnSide(tab, right = true)
        stage.scene = Scene(area, 900.0, 500.0)
        stage.show()
    }

    @AfterEach
    fun closeWatcher() = watcher.close()

    @Test
    fun `the window's Tests tab is the open one until it is closed, then a new one`(robot: FxRobot) {
        assertSame(tab, onFx { runs.createTab() })

        robot.interact { area.closeSelected() }

        assertEquals(emptyList(), asked, "nothing runs, nothing to ask")
        assertEquals(emptyList(), onFx { area.tabs })
        assertNotSame(tab, onFx { runs.createTab() })
    }

    @Test
    fun `closing the tab while a run goes asks, Cancel keeps both, and closing stops the run, the view and forgets it`(
        robot: FxRobot,
    ) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib one")
        val shown = onFx { runs.state.get() }

        robot.interact { area.closeSelected() }

        assertEquals(listOf(listOf("Tests are still running.")), asked)
        assertEquals(listOf(tab), onFx { area.tabs.toList() })
        assertTrue(onFx { runs.running.get() })
        assertEquals(0, processes.single().stops)

        answer = true
        robot.interact { area.closeSelected() }

        assertEquals(emptyList(), onFx { area.tabs })
        assertEquals(1, processes.single().stops)
        assertNull(onFx { runs.state.get().request })
        assertSame(shown, onFx { view.results.tree.root.value }, "the closed tab's view stopped following")
        assertFalse(onFx { runs.rerunEnabled.get() })
        waitUntil { !runs.running.get() }
        assertEquals(TestRunStatus.Stopped, onFx { shown.status.get() })
    }
}
