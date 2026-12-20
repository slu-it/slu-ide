package dev.sluide.ide.tests

import dev.sluide.editors.area.EditorArea
import dev.sluide.fileexplorer.FileAction
import dev.sluide.fileexplorer.FolderAction
import dev.sluide.fileexplorer.FolderActionResult
import dev.sluide.rusttests.RustTestLauncher
import dev.sluide.rusttests.RustTests
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRuns
import javafx.stage.Stage
import java.nio.file.Path

/**
 * What the window plugs into the test runs (ADR 0217): the Tests tab opens beside the source it was started from, a
 * result's file opens in the editor, the unsaved files under a run's root are asked about and saved, and the explorer
 * offers "Run Tests" where [RustTests] says it applies. Used on the FX thread.
 */
internal class WindowTestRuns(
    private val editorArea: EditorArea,
    private val testRuns: TestRuns,
    private val rustTests: RustTests,
    private val launcher: RustTestLauncher,
    private val projectFolder: () -> Path?,
) {
    /** The explorer's "Run Tests" for a `.rs` file inside a Cargo package; absent elsewhere. */
    val fileAction =
        FileAction("Run Tests", appliesTo = rustTests::appliesTo) { launcher.launch(it, null) }

    /** The explorer's "Run Tests" for a folder that is or lies inside a Cargo package or workspace; absent elsewhere. */
    val folderAction =
        FolderAction("Run Tests", appliesTo = rustTests::appliesTo) {
            launcher.launch(it, null)
            FolderActionResult.NONE
        }

    /** Sets the callbacks of the window's [TestRuns] and [RustTests] for the window shown on [stage]. */
    fun wire(stage: Stage) {
        testRuns.openTab = { from -> editorArea.openOnSide(testRuns.createTab(), opensOnRight(from)) }
        testRuns.openFile = { file, line -> editorArea.open(file, line - 1, 0) }
        testRuns.unsavedUnder = editorArea::dirtyUnder
        testRuns.save = { files -> saveAll(files, editorArea::save) }
        testRuns.dialogOwner = { stage }
        rustTests.projectFolder = projectFolder
        rustTests.sideOf = { file -> sourceSide(editorArea.isOnRight(file)) }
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
