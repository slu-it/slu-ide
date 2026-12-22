package dev.sluide.testruns.ui

import javafx.geometry.Insets
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.layout.HBox
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// UI tests: what tests-view.css gives the parts of the view is computed by CSS in a scene.
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class TestsViewLooksUiTest : TestsViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    @Test
    fun `the view's parts take their spacing and dimming from its stylesheet`(robot: FxRobot) {
        assertEquals(
            0.7,
            onFx {
                css()
                view.empty.opacity
            },
        )

        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib one", "took lib two 420 slow")
        robot.interact { runs.showNotice("No cargo found.", listOf(), null) }

        onFx { css() }
        assertEquals(Insets(2.0, 6.0, 2.0, 6.0), onFx { view.toolbar.padding })
        assertEquals(Insets(8.0), onFx { view.notice.padding })
        assertEquals(6.0, onFx { view.noticeActions.spacing })
        val split = onFx { view.node.lookup(".tests-split") as SplitPane }
        assertEquals(Insets.EMPTY, onFx { split.padding })
        assertEquals(0.4, onFx { split.dividers.single().position }, 0.001)
        val row = onFx { view.results.tree.lookup(".tests-row") as HBox }
        assertEquals(6.0, onFx { row.spacing })
        val timed = cellOf("unittests src/lib.rs", "two")
        assertEquals(
            listOf(0.65, 0.65),
            onFx { listOf(".tests-duration", ".tests-detail").map { timed.lookup(it)?.opacity } },
        )
    }

    @Test
    fun `No output is dimmed and a long notice wraps`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib one")
        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs", "one"))
            runs.showNotice("Cargo is off until the folder is trusted. ".repeat(12), listOf(), null)
        }

        assertEquals(
            0.7,
            onFx {
                css()
                view.output.noOutput.opacity
            },
        )
        val text =
            onFx {
                view.notice
                    .lookupAll(".label")
                    .filterIsInstance<Label>()
                    .first { it.text.startsWith("Cargo") }
            }
        assertTrue(onFx { text.height } > 2 * onFx { text.font.size }, "more than one line: ${onFx { text.height }}")
    }

    /** Applies the stylesheet and lays the scene out. */
    private fun css() {
        stage.scene.root.applyCss()
        stage.scene.root.layout()
    }
}
