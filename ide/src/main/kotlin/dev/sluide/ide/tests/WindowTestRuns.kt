package dev.sluide.ide.tests

import dev.sluide.editors.area.EditorArea
import dev.sluide.fileexplorer.FileAction
import dev.sluide.fileexplorer.FolderAction
import dev.sluide.fileexplorer.FolderActionResult
import dev.sluide.pythontests.PythonTestLauncher
import dev.sluide.pythontests.PythonTests
import dev.sluide.rustcommon.isRustSource
import dev.sluide.rusttests.RustTestLauncher
import dev.sluide.rusttests.RustTests
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRuns
import javafx.stage.Stage
import java.nio.file.Path

/**
 * What the window plugs into the test runs (ADR 0217, 0218): the Tests tab opens beside the source it was started
 * from, a result's file opens in the editor, the unsaved files under a run's root are asked about and saved, and the
 * explorer offers "Run Tests" where [RustTests] or [PythonTests] say it applies. Used on the FX thread.
 */
internal class WindowTestRuns(
    private val editorArea: EditorArea,
    private val testRuns: TestRuns,
    private val rustTests: RustTests,
    private val launcher: RustTestLauncher,
    private val pythonTests: PythonTests,
    private val pythonLauncher: PythonTestLauncher,
    /** A terminal tab of the window, reused by its name; [stage][Stage] owns its questions. */
    private val runInTerminal: (stage: Stage, folder: Path, name: String, command: String) -> Unit,
    private val projectFolder: () -> Path?,
) {
    /** The explorer's "Run Tests" for a `.rs` file inside a Cargo package or a Python test file; absent elsewhere. */
    val fileAction =
        FileAction("Run Tests", appliesTo = { appliesTo(fileTestLanguage(it), it) }) {
            launch(fileTestLanguage(it), it)
        }

    /**
     * The explorer's items for a folder that is or lies inside a Cargo package or workspace or a Python project
     * ([FolderTestItem]); absent elsewhere. An item asks its own language first and the other only if that answer
     * leaves it open: a folder's menu asks `appliesTo` 4 times where neither applies, 6 times where one does, 8 where
     * both do.
     */
    val folderActions =
        FolderTestItem.entries.map { item ->
            FolderAction(
                item.label,
                appliesTo = { item.offered({ rustTests.appliesTo(it) }, { pythonTests.appliesTo(it) }) },
            ) {
                launch(item.language, it)
                FolderActionResult.NONE
            }
        }

    private fun appliesTo(
        language: TestLanguage,
        path: Path,
    ): Boolean =
        when (language) {
            TestLanguage.RUST -> rustTests.appliesTo(path)
            TestLanguage.PYTHON -> pythonTests.appliesTo(path)
        }

    /** Runs the tests of [path]; the launcher's own notice answers if they no longer apply. */
    private fun launch(
        language: TestLanguage,
        path: Path,
    ) {
        when (language) {
            TestLanguage.RUST -> launcher.launch(path, null)
            TestLanguage.PYTHON -> pythonLauncher.launch(path, null)
        }
    }

    /** Sets the callbacks of the window's [TestRuns], [RustTests] and [PythonTests] for the window shown on [stage]. */
    fun wire(stage: Stage) {
        testRuns.openTab = { from -> editorArea.openOnSide(testRuns.createTab(), opensOnRight(from)) }
        testRuns.openFile = { file, line -> editorArea.open(file, line - 1, 0) }
        testRuns.unsavedUnder = editorArea::dirtyUnder
        testRuns.save = { files -> saveAll(files, editorArea::save) }
        testRuns.dialogOwner = { stage }
        rustTests.projectFolder = projectFolder
        rustTests.sideOf = { file -> sourceSide(editorArea.isOnRight(file)) }
        wirePythonTests(pythonTests, projectFolder, { sourceSide(editorArea.isOnRight(it)) }) { folder, name, command ->
            runInTerminal(stage, folder, name, command)
        }
    }
}

/** The side of the source whose tab is on the right side ([onRight]), `null` for a file without a tab. */
internal fun sourceSide(onRight: Boolean?): SourceSide? = onRight?.let { if (it) SourceSide.RIGHT else SourceSide.LEFT }

/** Whether the Tests tab opens on the right side for a run from [from]: unless the source is on the right. */
internal fun opensOnRight(from: SourceSide?): Boolean = from != SourceSide.RIGHT

/** Saves every one of [files] (a failed save does not skip the rest); whether all were saved. */
internal fun saveAll(
    files: List<Path>,
    save: (Path) -> Boolean,
): Boolean = files.map(save).all { it }

/** Which language's tests a "Run Tests" runs. */
internal enum class TestLanguage { RUST, PYTHON }

/** Whose "Run Tests" a file gets. */
internal fun fileTestLanguage(file: Path): TestLanguage =
    if (isRustSource(file)) TestLanguage.RUST else TestLanguage.PYTHON

/** The items of a folder's menu that run tests, each offered for one combination of the languages that apply. */
internal enum class FolderTestItem(
    val label: String,
    val language: TestLanguage,
    private val whereRust: Boolean,
    private val wherePython: Boolean,
) {
    ONLY_RUST("Run Tests", TestLanguage.RUST, whereRust = true, wherePython = false),
    ONLY_PYTHON("Run Tests", TestLanguage.PYTHON, whereRust = false, wherePython = true),
    RUST_OF_BOTH("Run Rust Tests", TestLanguage.RUST, whereRust = true, wherePython = true),
    PYTHON_OF_BOTH("Run Python Tests", TestLanguage.PYTHON, whereRust = true, wherePython = true),
    ;

    /** Whether a folder's menu lists this item, by whether Rust tests ([rust]) and Python tests ([python]) apply. */
    fun offered(
        rust: () -> Boolean,
        python: () -> Boolean,
    ): Boolean {
        fun rustFits() = rust() == whereRust

        fun pythonFits() = python() == wherePython
        return if (language == TestLanguage.RUST) rustFits() && pythonFits() else pythonFits() && rustFits()
    }
}

/** Sets the callbacks of the window's [PythonTests]. */
internal fun wirePythonTests(
    tests: PythonTests,
    projectFolder: () -> Path?,
    sideOf: (Path) -> SourceSide?,
    runInTerminal: (folder: Path, name: String, command: String) -> Unit,
) {
    tests.projectFolder = projectFolder
    tests.sideOf = sideOf
    tests.runInTerminal = runInTerminal
}
