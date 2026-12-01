package dev.sluide.converting

import dev.sluide.converting.data.DataFamily
import dev.sluide.converting.model.ConvertingScheduler
import dev.sluide.editors.core.TestHighlighters
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.FontSpec
import dev.sluide.settings.SettingsStore
import javafx.application.Platform
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.time.Duration

/** The tab the tool creates shows both sides highlighted through the registry the tool was given. Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ConvertingTabUiTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var tab: dev.sluide.editors.area.EditorTab

    private val immediate =
        object : ConvertingScheduler {
            override fun schedule(
                delay: Duration,
                task: () -> Unit,
            ): () -> Unit {
                task()
                return {}
            }
        }

    private lateinit var converting: Converting

    @Start
    fun start(stage: Stage) {
        val fonts = FontArea.entries.associateWith { FontSpec("Monospaced", 13.0) }
        val fontSettings = FontSettings(SettingsStore(dir.resolve("settings.properties")), fonts)
        converting =
            Converting(listOf(DataFamily()), fontSettings, TestHighlighters.registry, Platform::runLater, immediate)
        converting.open("""{"a": 1}""", "json")
        tab = converting.createTab()
        stage.scene = Scene(tab.content as Parent, 900.0, 500.0)
        stage.show()
    }

    @Test
    fun `the created tab highlights JSON and the YAML it converts to`() {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils
                .asyncFx<Boolean> {
                    val left = tab.content.lookup("#converting-left").lookup(".code-area") as CodeArea
                    val right = tab.content.lookup("#converting-right").lookup(".code-area") as CodeArea
                    "property" in left.getStyleOfChar(1) && "property" in right.getStyleOfChar(0)
                }.get()
        }
    }
}
