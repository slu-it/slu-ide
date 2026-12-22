package dev.sluide.testruns

import dev.sluide.backgroundtasks.BackgroundTasks
import java.nio.file.Path

/**
 * A real [TestRuns] for another module's test of a whole run, without a JavaFX toolkit: it starts real commands in the
 * login shell of [environment] and tails real report files below [reportParent]; what it would do on the JavaFX thread
 * goes to [dispatch], which the test runs on its own.
 */
fun testRunsWithoutToolkit(
    environment: Map<String, String>,
    reportParent: Path,
    dispatch: (Runnable) -> Unit,
): TestRuns =
    TestRuns(BackgroundTasks.forTests(), environment).also {
        it.dispatch = dispatch
        it.reportParent = reportParent
    }

/** The text of the notice the Tests tab would show, `null` for none: for another module's test. */
fun TestRuns.noticeText(): String? = notice.get()?.text

/** The links of that notice, empty for none. */
fun TestRuns.noticeActions(): List<TestRunAction> = notice.get()?.actions.orEmpty()
