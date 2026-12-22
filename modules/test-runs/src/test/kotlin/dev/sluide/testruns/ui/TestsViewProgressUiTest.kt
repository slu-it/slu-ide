package dev.sluide.testruns.ui

import dev.sluide.testruns.TestNodeStatus
import javafx.scene.control.Label
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.kordamp.ikonli.javafx.FontIcon
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

// UI tests: a test's row while it runs and once it ended is a cell bound to its node, and the tree's rows follow it; the
// texts and rules behind them are unit-tested (StatusTextsTest, TreeRulesTest).
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class TestsViewProgressUiTest : TestsViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** What the row of the test [labels] shows: its icon and its visible texts in their order. */
    private fun shownBy(vararg labels: String): List<String> {
        val cell = cellOf(*labels)
        return onFx {
            val icon = cell.lookup(".ikonli-font-icon") as FontIcon
            listOf(icon.iconLiteral) +
                cell
                    .lookupAll(".label")
                    .filterIsInstance<Label>()
                    .filter { it.isVisible }
                    .map { it.text }
        }
    }

    @Test
    fun `a started test's row shows it running, then its duration between its name and its detail`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "start lib slow", "took lib quick 4")
        assertEquals(
            listOf(statusIcon(TestNodeStatus.RUNNING), "slow"),
            shownBy("unittests src/lib.rs", "slow"),
        )

        print("took lib slow 420 at last")

        val passed = statusIcon(TestNodeStatus.PASSED)
        assertEquals(listOf(passed, "slow", "0.42 s", "at last"), shownBy("unittests src/lib.rs", "slow"))
        assertEquals(listOf(passed, "quick"), shownBy("unittests src/lib.rs", "quick"))
        val hidden = cellOf("unittests src/lib.rs", "quick")
        assertFalse(onFx { hidden.lookup(".tests-duration").isManaged }, "no gap for a time that is not shown")
    }

    @Test
    fun `Hide Passed shows a running test and hides it with its module once it passes`(robot: FxRobot) {
        robot.interact { view.hidePassed.fire() }
        run(robot)

        print("suite lib unittests src/lib.rs", "start lib m::slow")
        assertEquals(listOf("+cargo test", "  +unittests src/lib.rs", "    m", "      slow"), rows())

        print("ok lib m::slow")
        assertEquals(listOf("cargo test"), rows())
    }
}
